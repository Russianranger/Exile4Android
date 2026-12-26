/*
 * Gives the processor for a second what a game like this gives it for every picture, and counts how often it gets through.
 * The game's program has to be translated on this device, and so has this one. So this tells what the translation leaves.
 *
 * One round is a thousandth of a second on a PC. It moves the bones of 256 figures and 24576 sparks, goes through 4096 things
 * one after the other, asks each what it is and adds up what it can do, puts those that are near in the order in which they
 * would be drawn, fetches 1500 values from far away in memory, and counts in numbers that all threads share.
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <emmintrin.h>
#include <stdlib.h>
#include "check.h"

enum { FIGURES = 256, BONES = 64, SPARKS = 24576, THINGS = 4096, ABILITIES = 1 << 15, FAR_AWAY = 1 << 24, READS = 1500 };

typedef struct { __m128 row[4]; } matrix;
typedef struct { __m128 turn, move; } key;
typedef struct { __m128 place, look; } corner;
typedef struct thing {
    struct thing *next;
    float x, y, z, life, speed;
    int kind, level;
    unsigned what[12];
    float sums[8];
    int kept[34];
} thing;   /* 256 bytes */
typedef struct { unsigned name; float worth; } ability;
typedef struct {
    matrix pose[FIGURES][BONES];
    key keys[2][BONES];
    int parent[BONES];
    float x[SPARKS], y[SPARKS], z[SPARKS], vx[SPARKS], vy[SPARKS], vz[SPARKS], life[SPARKS], spin[SPARKS];
    corner corners[SPARKS][4];
    thing things[THINGS];
    ability abilities[ABILITIES];
    unsigned long long order[THINGS];
    unsigned seed, place;
    double sum;
} world;

static unsigned *far_away;   /* A long way through 64 MB, each value says where the next one is. */
static volatile LONG64 shared[8 * 64];
static volatile LONG ready, go, stop;
static LONG64 rounds[64];

static unsigned dice(world *w)
{
    w->seed ^= w->seed << 13;
    w->seed ^= w->seed >> 17;
    return w->seed ^= w->seed << 5;
}
static float part(world *w) { return (dice(w) >> 8) * (1.0f / 16777216); }

static __m128 spread(__m128 v, int which)
{
    return which == 0 ? _mm_shuffle_ps(v, v, 0x00) : which == 1 ? _mm_shuffle_ps(v, v, 0x55) : which == 2 ? _mm_shuffle_ps(v, v, 0xaa) : _mm_shuffle_ps(v, v, 0xff);
}

/* The bones of a figure hang on each other. Each is somewhere between two known poses. */
static void figures(world *w)
{
    static const matrix upright = {{{1, 0, 0, 0}, {0, 1, 0, 0}, {0, 0, 1, 0}, {0, 0, 0, 1}}};
    const __m128 xyz = _mm_castsi128_ps(_mm_set_epi32(0, -1, -1, -1)), one = _mm_set1_ps(1);
    for (int f = 0; f < FIGURES; f++) {
        const __m128 much = _mm_set1_ps(part(w));
        matrix *pose = w->pose[f];
        for (int i = 0; i < BONES; i++) {
            const key *from = &w->keys[0][i], *to = &w->keys[1][i];
            const matrix *up = i ? &pose[w->parent[i]] : &upright;
            __m128 q = _mm_add_ps(from->turn, _mm_mul_ps(much, _mm_sub_ps(to->turn, from->turn)));
            __m128 length = _mm_mul_ps(q, q);
            length = _mm_add_ps(length, _mm_shuffle_ps(length, length, _MM_SHUFFLE(2, 3, 0, 1)));
            length = _mm_add_ps(length, _mm_shuffle_ps(length, length, _MM_SHUFFLE(1, 0, 3, 2)));
            q = _mm_div_ps(q, _mm_sqrt_ps(length));
            /* The turn, as the first three rows of a matrix */
            __m128 twice = _mm_add_ps(q, q), squares = _mm_mul_ps(twice, q);
            __m128 cross = _mm_mul_ps(twice, _mm_shuffle_ps(q, q, _MM_SHUFFLE(3, 0, 2, 1)));
            __m128 lean = _mm_mul_ps(spread(q, 3), _mm_shuffle_ps(twice, twice, _MM_SHUFFLE(3, 1, 0, 2)));
            __m128 straight = _mm_sub_ps(_mm_sub_ps(one, _mm_shuffle_ps(squares, squares, _MM_SHUFFLE(3, 0, 0, 1))), _mm_shuffle_ps(squares, squares, _MM_SHUFFLE(3, 1, 2, 2)));
            __m128 plus = _mm_and_ps(_mm_add_ps(cross, lean), xyz), minus = _mm_and_ps(_mm_sub_ps(cross, lean), xyz);
            straight = _mm_and_ps(straight, xyz);
            __m128 own[4] = {_mm_shuffle_ps(_mm_unpacklo_ps(straight, plus), minus, _MM_SHUFFLE(3, 2, 1, 0)),
                             _mm_shuffle_ps(_mm_unpacklo_ps(minus, straight), plus, _MM_SHUFFLE(3, 1, 3, 0)),
                             _mm_shuffle_ps(_mm_shuffle_ps(plus, minus, _MM_SHUFFLE(1, 1, 2, 2)), straight, _MM_SHUFFLE(3, 2, 2, 0)),
                             _mm_add_ps(from->move, _mm_mul_ps(much, _mm_sub_ps(to->move, from->move)))};
            for (int r = 0; r < 4; r++) {
                __m128 sum = _mm_mul_ps(spread(own[r], 0), up->row[0]);
                sum = _mm_add_ps(sum, _mm_mul_ps(spread(own[r], 1), up->row[1]));
                sum = _mm_add_ps(sum, _mm_mul_ps(spread(own[r], 2), up->row[2]));
                pose[i].row[r] = _mm_add_ps(sum, _mm_mul_ps(spread(own[r], 3), up->row[3]));
            }
        }
        w->sum += _mm_cvtss_f32(pose[BONES - 1].row[3]);
    }
}

/* Sparks fly, turn, fade and begin anew, four at a time. Each becomes a small square for the graphics chip. */
static void sparks(world *w)
{
    const __m128 step = _mm_set1_ps(0.016f), pull = _mm_set1_ps(-0.16f), none = _mm_setzero_ps(), one = _mm_set1_ps(1), drag = _mm_set1_ps(0.985f);
    const __m128 near_ = _mm_set1_ps(4 / 3.14159265f), bend = _mm_set1_ps(-4 / (3.14159265f * 3.14159265f)), sign = _mm_castsi128_ps(_mm_set1_epi32(0x7fffffff));
    const __m128 quarter = _mm_set1_ps(3.14159265f / 2), turn = _mm_set1_ps(2 * 3.14159265f), half_turn = _mm_set1_ps(3.14159265f);
    const __m128 bright = _mm_set1_ps(255), warm = _mm_set1_ps(0.7f), across[4] = {_mm_set_ps(0, 0, 0, 1), _mm_set_ps(0, 0, 1, 1), _mm_set_ps(0, 0, 1, 0), _mm_set_ps(0, 0, 0, 0)};
    for (int i = 0; i < SPARKS; i += 4) {
        __m128 vx = _mm_mul_ps(_mm_load_ps(w->vx + i), drag), vz = _mm_mul_ps(_mm_load_ps(w->vz + i), drag);
        __m128 vy = _mm_add_ps(_mm_mul_ps(_mm_load_ps(w->vy + i), drag), pull), life = _mm_sub_ps(_mm_load_ps(w->life + i), step);
        __m128 x = _mm_add_ps(_mm_load_ps(w->x + i), _mm_mul_ps(vx, step));
        __m128 y = _mm_add_ps(_mm_load_ps(w->y + i), _mm_mul_ps(vy, step));
        __m128 z = _mm_add_ps(_mm_load_ps(w->z + i), _mm_mul_ps(vz, step));
        __m128 angle = _mm_add_ps(_mm_load_ps(w->spin + i), _mm_mul_ps(vx, step));
        angle = _mm_sub_ps(angle, _mm_and_ps(_mm_cmpgt_ps(angle, half_turn), turn));
        _mm_store_ps(w->vx + i, vx);
        _mm_store_ps(w->vy + i, vy);
        _mm_store_ps(w->vz + i, vz);
        _mm_store_ps(w->life + i, life);
        _mm_store_ps(w->x + i, x);
        _mm_store_ps(w->y + i, y);
        _mm_store_ps(w->z + i, z);
        _mm_store_ps(w->spin + i, angle);
        for (int over = _mm_movemask_ps(_mm_cmplt_ps(life, none)); over; over &= over - 1) {
            int at = i + __builtin_ctz(over);
            w->x[at] = w->y[at] = w->z[at] = 0;
            w->vx[at] = part(w) - 0.5f, w->vy[at] = 2 + part(w), w->vz[at] = part(w) - 0.5f;
            w->life[at] = 0.5f + part(w), w->spin[at] = part(w);
        }
        /* Sine and cosine as two bent lines, which is close enough for a spark. */
        __m128 other = _mm_add_ps(angle, quarter);
        other = _mm_sub_ps(other, _mm_and_ps(_mm_cmpgt_ps(other, half_turn), turn));
        __m128 sine = _mm_add_ps(_mm_mul_ps(near_, angle), _mm_mul_ps(_mm_mul_ps(bend, angle), _mm_and_ps(angle, sign)));
        __m128 cosine = _mm_add_ps(_mm_mul_ps(near_, other), _mm_mul_ps(_mm_mul_ps(bend, other), _mm_and_ps(other, sign)));
        __m128 fade = _mm_max_ps(none, _mm_min_ps(one, life)), size = _mm_mul_ps(_mm_mul_ps(fade, _mm_sub_ps(_mm_set1_ps(3), _mm_add_ps(fade, fade))), fade);
        __m128i color = _mm_or_si128(_mm_cvtps_epi32(_mm_mul_ps(fade, bright)), _mm_slli_epi32(_mm_cvtps_epi32(_mm_mul_ps(_mm_mul_ps(fade, warm), bright)), 8));
        color = _mm_or_si128(color, _mm_slli_epi32(_mm_cvtps_epi32(_mm_mul_ps(size, bright)), 24));
        __m128 a = _mm_mul_ps(cosine, size), b = _mm_mul_ps(sine, size);
        for (int c = 0; c < 4; c++) {
            __m128 px = c & 2 ? _mm_sub_ps(x, a) : _mm_add_ps(x, a), py = c & 2 ? _mm_sub_ps(y, b) : _mm_add_ps(y, b), pz = z, pw = _mm_castsi128_ps(color);
            px = c == 1 || c == 2 ? _mm_sub_ps(px, b) : _mm_add_ps(px, b);
            py = c == 1 || c == 2 ? _mm_add_ps(py, a) : _mm_sub_ps(py, a);
            _MM_TRANSPOSE4_PS(px, py, pz, pw);
            _mm_store_ps((float *)&w->corners[i][c].place, px), _mm_store_ps((float *)&w->corners[i][c].look, across[c]);
            _mm_store_ps((float *)&w->corners[i + 1][c].place, py), _mm_store_ps((float *)&w->corners[i + 1][c].look, across[c]);
            _mm_store_ps((float *)&w->corners[i + 2][c].place, pz), _mm_store_ps((float *)&w->corners[i + 2][c].look, across[c]);
            _mm_store_ps((float *)&w->corners[i + 3][c].place, pw), _mm_store_ps((float *)&w->corners[i + 3][c].look, across[c]);
        }
    }
    w->sum += _mm_cvtss_f32(w->corners[SPARKS / 2][1].place);
}

static float look_up(const world *w, unsigned name)
{
    for (unsigned i = name * 2654435761u >> 17;; i = (i + 1) & (ABILITIES - 1)) {
        if (w->abilities[i].name == name) return w->abilities[i].worth;
        if (!w->abilities[i].name) return 0;
    }
}

static float walks(world *w, thing *t)
{
    t->x += t->speed * 0.016f;
    if (t->x > 100) t->x -= 200, t->level++;
    return look_up(w, t->what[0]) + look_up(w, t->what[1]) * t->level;
}
static float fights(world *w, thing *t)
{
    float hit = look_up(w, t->what[2]) * (1 + look_up(w, t->what[3])) - t->sums[1];
    if (hit > t->life * 0.1f) t->life -= hit * 0.01f;
    else t->life += 0.25f;
    if (t->life < 1) t->life = 100;
    return hit;
}
static float waits(world *w, thing *t)
{
    (void)w;
    t->kept[t->level++ & 31]++;
    return t->sums[2];
}
static float adds(world *w, thing *t)
{
    float all = 0, more = 1;
    for (int i = 4; i < 10; i++) {
        float worth = look_up(w, t->what[i]);
        if (t->what[i] & 1) more *= 1 + worth * 0.01f;
        else all += worth;
    }
    t->sums[t->level & 7] = all * more;
    return all;
}

/* Everything in the area, in the order in which it came there. Each kind does something else. */
static void area(world *w)
{
    static float (*const does[4])(world *, thing *) = {walks, fights, waits, adds};
    float all = 0;
    int drawn = 0;
    for (thing *t = w->things; t; t = t->next) {
        all += does[t->kind](w, t);
        float far_off = t->x * t->x + t->y * t->y + t->z * t->z;
        if (far_off < 6000) {
            w->order[drawn] = (unsigned long long)(t->what[11] & 0xffff) << 48 | (unsigned long long)(unsigned)(far_off * 1000) << 16 | drawn;
            drawn++;
        }
    }
    w->sum += all;
    /* Sorts what is near by its material, and then from front to back. */
    static const int gaps[] = {701, 301, 132, 57, 23, 10, 4, 1};
    for (int g = 0; g < 8; g++)
        for (int i = gaps[g]; i < drawn; i++) {
            unsigned long long now = w->order[i];
            int j = i;
            for (; j >= gaps[g] && w->order[j - gaps[g]] > now; j -= gaps[g]) w->order[j] = w->order[j - gaps[g]];
            w->order[j] = now;
        }
    w->sum += w->order[drawn / 2] & 255;
}

static void memory(world *w)
{
    unsigned at = w->place;
    for (int i = 0; i < READS; i++) at = far_away[at];
    w->place = at;
}

static void round_of(world *w, int thread)
{
    figures(w);
    sparks(w);
    area(w);
    memory(w);
    for (int i = 0; i < 64; i++) {
        InterlockedIncrement64(&shared[(thread & 63) * 8]);
        if (!(i & 3)) InterlockedIncrement64(&shared[0]);
    }
}

static DWORD WINAPI work(void *number)
{
    int thread = (int)(LONG_PTR)number;
    world *w = VirtualAlloc(NULL, sizeof *w, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!w) return 1;
    _mm_setcsr(_mm_getcsr() | 0x8040);   /* As games do it: what is almost nothing counts as nothing. */
    w->seed = 2463534242u + thread * 7919;
    w->place = dice(w) & (FAR_AWAY - 1);
    for (int i = 0; i < BONES; i++) {
        w->parent[i] = i ? dice(w) % i : 0;
        for (int k = 0; k < 2; k++) {
            w->keys[k][i].turn = _mm_set_ps(1, part(w) - 0.5f, part(w) - 0.5f, part(w) - 0.5f);
            w->keys[k][i].move = _mm_set_ps(0, part(w), part(w), part(w));
        }
    }
    for (int i = 0; i < SPARKS; i++) w->vx[i] = part(w), w->vy[i] = part(w), w->vz[i] = part(w), w->life[i] = part(w), w->spin[i] = part(w);
    /* Two thirds of the places are taken, so some have to be looked for a little longer. */
    static const int taken = ABILITIES * 2 / 3;
    for (int i = 0; i < taken; i++) {
        unsigned name = i * 2 + 2 + (i & 1), at = name * 2654435761u >> 17;
        while (w->abilities[at].name) at = (at + 1) & (ABILITIES - 1);
        w->abilities[at] = (ability){name, part(w) * 20};
    }
    for (int i = 0; i < THINGS; i++) {
        thing *t = &w->things[i];
        t->x = part(w) * 200 - 100, t->y = part(w) * 200 - 100, t->z = 0;
        t->life = 100, t->speed = part(w) * 40, t->kind = dice(w) & 3, t->level = dice(w) & 63;
        for (int k = 0; k < 12; k++) { int which = dice(w) % taken; t->what[k] = which * 2 + 2 + (which & 1); }
    }
    /* A walk through all of them in no order. */
    unsigned short way[THINGS];
    for (int i = 0; i < THINGS; i++) way[i] = i;
    for (int i = THINGS - 1; i > 1; i--) { int j = 1 + dice(w) % i; unsigned short a = way[i]; way[i] = way[j]; way[j] = a; }
    for (int i = 0; i < THINGS; i++) w->things[way[i]].next = i + 1 < THINGS ? &w->things[way[i + 1]] : NULL;
    /* Before it counts, everything has to be translated, and the core at its full speed. */
    for (int i = 0; !go; i++) {
        round_of(w, thread);
        if (i == 20) InterlockedIncrement(&ready);
    }
    LONG64 count = 0;
    for (; !stop; count++) round_of(w, thread);
    rounds[thread] = count;
    return w->sum == 0.12345;
}

/*
 * "watch.exe speed <threads> <cores, hexadecimal> <milliseconds>". Its exit code is how many rounds all threads together get
 * through in ten seconds, or 0 if it could not be measured.
 */
unsigned speed(const char *arguments)
{
    char *more;
    int threads = strtol(arguments, &more, 10);
    DWORD_PTR cores = strtoul(more, &more, 16);
    DWORD time = strtoul(more, NULL, 10);
    HANDLE all[64];
    LARGE_INTEGER begin, end, second;
    LONG64 count = 0;
    if (threads < 1 || threads > 64 || time < 10 || time > 60000) return 0;
    if (cores) SetProcessAffinityMask(GetCurrentProcess(), cores);
    if (!(far_away = VirtualAlloc(NULL, FAR_AWAY * sizeof *far_away, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE))) return 0;
    /* One way through all of it that comes back only at the end: the numbers of such a series never repeat before. */
    for (unsigned i = 0, at = 1; i < FAR_AWAY; i++) {
        unsigned next = (at * 1664525u + 1013904223u) & (FAR_AWAY - 1);
        far_away[at] = next;
        at = next;
    }
    for (int i = 0; i < threads; i++)
        if (!(all[i] = CreateThread(NULL, 0, work, (void *)(LONG_PTR)i, 0, NULL))) return 0;
    for (int i = 0; ready < threads; i++, Sleep(10)) if (i > 2000) return 0;
    Sleep(300);
    QueryPerformanceFrequency(&second);
    QueryPerformanceCounter(&begin);
    go = 1;
    Sleep(time);
    stop = 1;
    QueryPerformanceCounter(&end);
    for (int i = 0; i < threads; i++) {
        WaitForSingleObject(all[i], 10000);
        count += rounds[i];
    }
    double took = (double)(end.QuadPart - begin.QuadPart) / second.QuadPart;
    return took > 0 ? (unsigned)(count * 10 / took) : 0;
}
