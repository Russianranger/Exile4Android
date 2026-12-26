// Makes a stand-in for the game's archive that is as large as the real one: about 70 GB, 1.2 million files, 40,000 bundles.
// make_client.py makes the small one, and the program beside this archive. Almost everything here is a hole in the file, so
// it takes little space. Only the files that LocalExile packs for its servers have contents: made-up text of about the
// real amount. The numbers come from LocalExile's own documents. The bundles are stored uncompressed, which the format
// allows. So this shows the work with the real sizes and numbers, but not the time that the game's compression takes.
//
//   make_full_client <Content.ggpk> [files] [bundles] [gigabytes] [packed files] <login list
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <map>
#include <memory>
#include <string>
#include <unistd.h>
#include <vector>
using namespace std;
typedef vector<uint8_t> Bytes;

static uint64_t seed = 7;
static uint32_t rnd(uint32_t below) {  // The same archive every time.
    seed ^= seed << 13, seed ^= seed >> 7, seed ^= seed << 17;
    return (seed >> 16) % below;
}
template <class T> static void put(Bytes &out, T value) {
    out.insert(out.end(), (uint8_t *)&value, (uint8_t *)&value + sizeof value);
}
static void put(Bytes &out, const string &text) { out.insert(out.end(), text.begin(), text.end()); }
static string lower(string text) {
    for (char &c : text) c = tolower(c);
    return text;
}

static uint64_t murmur64a(const string &data) {
    const uint64_t m = 0xc6a4a7935bd1e995;
    uint64_t h = 0x1337b33f ^ data.size() * m;
    for (size_t i = 0; i < data.size(); i += 8) {
        uint64_t k = 0;
        size_t n = min<size_t>(8, data.size() - i);
        memcpy(&k, &data[i], n);
        if (n == 8) k *= m, k ^= k >> 47, k *= m;
        h ^= k, h *= m;
    }
    h ^= h >> 47, h *= m;
    return h ^ h >> 47;
}
static uint32_t murmur2(const string &name) {  // Of the name in UTF-16. All names here are plain ASCII.
    const uint32_t m = 0x5bd1e995;
    string text = lower(name);
    uint32_t h = 2 * text.size();
    size_t i = 0;
    for (; i + 2 <= text.size(); i += 2) {
        uint32_t k = (uint8_t)text[i] | (uint8_t)text[i + 1] << 16;
        k *= m, k ^= k >> 24, k *= m, h *= m, h ^= k;
    }
    if (i < text.size()) h ^= (uint8_t)text[i], h *= m;
    h ^= h >> 13, h *= m;
    return h ^ h >> 15;
}

static Bytes bundle(const Bytes &data) {
    const size_t granularity = 0x40000, chunks = (data.size() + granularity - 1) / granularity;
    const int64_t stored = data.size() + 2 * chunks;
    Bytes out;
    put<int32_t>(out, data.size()), put<int32_t>(out, stored), put<int32_t>(out, 48 + 4 * chunks);
    put<int32_t>(out, 8), put<int32_t>(out, 1), put<int64_t>(out, data.size()), put<int64_t>(out, stored);
    put<int32_t>(out, chunks), put<int32_t>(out, granularity);
    for (int i = 0; i < 4; i++) put<int32_t>(out, 0);
    for (size_t i = 0; i < chunks; i++) put<int32_t>(out, 2 + min(granularity, data.size() - i * granularity));
    for (size_t at = 0; at < data.size(); at += granularity) {
        out.push_back(0xcc), out.push_back(0x06);
        out.insert(out.end(), data.begin() + at, data.begin() + min(at + granularity, data.size()));
    }
    return out;
}

static const char *words[] = {"Metadata", "Terrain", "Objects", "Monsters", "Effects", "Spells", "Doodads", "Chests", "Leagues", "Act1",
    "Act5", "Dungeon", "Prison", "Forest", "Beach", "Temple", "Sewers", "Ruins", "Cave", "Library", "Slums", "Harbour", "Mansion", "Garden", "Vaal",
    "wall", "floor", "door", "corner", "edge", "bridge", "stairs", "pillar", "roof", "rubble", "water", "lava", "fence", "gate", "arch"};
static const char *kinds[] = {".ao", ".ao", ".ao", ".ot", ".ot", ".ot", ".arm", ".tdt", ".tdt", ".tsi", ".et", ".gt", ".amd", ".tmd", ".tgr", ".ecf"};
static const char *lines[] = {"version 2\r\nextends \"%s/%s\"\r\n\r\n", "AnimationController\r\n{\r\n\tmetadata = \"%s/%s.amd\"\r\n\tdefault_animation = \"idle\"\r\n}\r\n",
    "FixedMesh\r\n{\r\n\tfixed_mesh = \"Art/Models/%s/%s.fmt\"\r\n}\r\n", "Positioned\r\n{\r\n\tobject_size = 3\r\n\tcollision_only_vs = \"%s.%s\"\r\n}\r\n",
    "SoundEvents\r\n{\r\n\tsoundbank = \"Audio/Sound Effects/%s/%s.bank\"\r\n}\r\n", "\tattached_object = \"<root> %s/%s.ao\"\r\n"};
static string word() { return words[rnd(sizeof words / sizeof *words)]; }
// Text the way the game writes it, in UTF-16.
static Bytes text(size_t length) {
    string s;
    while (s.size() < length / 2) {
        char line[400];
        string where = word() + "/" + word(), what = word() + "_" + to_string(rnd(9999));
        snprintf(line, sizeof line, lines[rnd(6)], where.c_str(), what.c_str());
        s += line;
    }
    Bytes out = {0xff, 0xfe};
    for (char c : s) out.push_back(c), out.push_back(0);
    return out;
}

struct File { string path; int bundle, offset, size; };
// A folder of the archive, or a file with its place.
struct Node {
    map<string, unique_ptr<Node>> in;
    int64_t at = -1;
};
static int out;
static int64_t used = 28;
static void write(const Bytes &data, int64_t at) {
    for (size_t done = 0; done < data.size();) {
        ssize_t n = pwrite(out, &data[done], data.size() - done, at + done);
        if (n <= 0) perror("write"), exit(2);
        done += n;
    }
}
static Bytes head(const char *kind, uint32_t length) {
    Bytes b;
    put<uint32_t>(b, length), put(b, string(kind, 4));
    return b;
}
static void digest(Bytes &b) { for (int i = 0; i < 8; i++) put<uint32_t>(b, rnd(1u << 31) | 1); }
static void name(Bytes &b, const string &s) {
    for (char c : s) b.push_back(c), b.push_back(0);
    b.push_back(0), b.push_back(0);
}
// Without data it leaves a hole of that size.
static int64_t file(const string &title, const Bytes *data, int64_t size, const uint8_t *sum = nullptr) {
    int64_t at = used;
    Bytes b = head("FILE", 44 + 2 * (title.size() + 1) + size);
    put<uint32_t>(b, title.size() + 1);
    if (sum) b.insert(b.end(), sum, sum + 32);
    else digest(b);
    name(b, title);
    used += b.size() + size;
    write(b, at);
    if (data) write(*data, at + b.size());
    return at;
}
static int64_t folder(const string &title, Node &node) {
    vector<pair<uint32_t, int64_t>> entries;
    for (auto &child : node.in)
        entries.push_back({murmur2(child.first), child.second->at >= 0 ? child.second->at : folder(child.first, *child.second)});
    sort(entries.begin(), entries.end());
    int64_t at = used;
    Bytes b = head("PDIR", 48 + 2 * (title.size() + 1) + 12 * entries.size());
    put<uint32_t>(b, title.size() + 1), put<uint32_t>(b, entries.size());
    digest(b), name(b, title);
    for (auto &entry : entries) put(b, entry.first), put(b, entry.second);
    write(b, at), used += b.size();
    return at;
}
static Node &place(Node &root, const string &path) {
    Node *node = &root;
    for (size_t from = 0, to; from <= path.size(); from = to + 1) {
        to = min(path.find('/', from), path.size());
        auto &next = node->in[path.substr(from, to - from)];
        if (!next) next.reset(new Node);
        node = next.get();
    }
    return *node;
}

int main(int count, char **values) {
    if (count < 2) return fprintf(stderr, "Pass the file to make.\n"), 1;
    const int files = count > 2 ? atoi(values[2]) : 1200000, bundles = count > 3 ? atoi(values[3]) : 40000;
    const int64_t size = (int64_t)(count > 4 ? atoi(values[4]) : 70) << 30;
    const int packed = count > 5 ? atoi(values[5]) : 132753, mixed = max(1, bundles / 16);
    out = open(values[1], O_CREAT | O_TRUNC | O_RDWR, 0644);
    if (out < 0) return perror(values[1]), 2;

    // The files, folder by folder. Those that get packed are in every sixteenth bundle.
    vector<File> all;
    vector<Bytes> contents(mixed);
    vector<string> titles(bundles);
    Bytes table, folders;
    int folderCount = 0, made = 0;
    const char *single[] = {"Data/WorldAreas.datc64", "Data/Topologies.datc64", "metadata/passiveskillgraph.psg"};
    for (int i = 0; i < bundles; i++) titles[i] = "Folders/" + word() + "/" + word() + "/" + word() + "/" + to_string(i);
    while ((int)all.size() < files) {
        int inside = all.empty() ? 3 : min<int>(1 + rnd(48), files - all.size()), start = table.size();
        string base = all.empty() ? "" : word() + "/" + word() + "/" + word() + "_" + to_string(folderCount) + "/";
        if (!base.empty()) put<uint32_t>(table, 0), put<uint32_t>(table, 1), put(table, base), table.push_back(0), put<uint32_t>(table, 0);
        bool wanted = all.empty() || (int64_t)made * files < (int64_t)packed * (int64_t)all.size();
        for (int i = 0; i < inside; i++) {
            string title = base.empty() ? single[i] : word() + to_string(i);
            File f;
            if (wanted && made < packed) {
                int at = (int64_t)made++ * mixed / packed;
                Bytes data = text(400 + rnd(200) * rnd(65));
                f = {"", at * 16, (int)contents[at].size(), (int)data.size()};
                contents[at].insert(contents[at].end(), data.begin(), data.end());
                if (!base.empty()) title += kinds[rnd(16)];
            } else {
                int at;
                do at = rnd(bundles); while (at % 16 == 0);
                f = {"", at, (int)rnd(1 << 20), (int)(1000 + rnd(1 << 18))};
                title += rnd(3) ? ".dds" : ".sm";
            }
            f.path = base + title;
            all.push_back(f);
            put<uint32_t>(table, 1), put(table, title), table.push_back(0);
        }
        put(folders, murmur64a(lower(base.substr(0, base.empty() ? 0 : base.size() - 1))));
        put<int32_t>(folders, start), put<int32_t>(folders, table.size() - start), put<int32_t>(folders, table.size() - start);
        folderCount++;
    }

    Bytes index;
    put<int32_t>(index, bundles);
    for (int i = 0; i < bundles; i++) {
        bool full = i % 16 == 0 && i / 16 < mixed;
        put<int32_t>(index, titles[i].size()), put(index, titles[i]), put<int32_t>(index, full ? contents[i / 16].size() : 1 << 21);
    }
    put<int32_t>(index, all.size());
    for (const File &f : all) put(index, murmur64a(lower(f.path))), put<int32_t>(index, f.bundle), put<int32_t>(index, f.offset), put<int32_t>(index, f.size);
    put<int32_t>(index, folderCount);
    index.insert(index.end(), folders.begin(), folders.end());
    Bytes paths = bundle(table);
    index.insert(index.end(), paths.begin(), paths.end());
    Bytes whole = bundle(index);

    // The archive. The list of login servers comes from make_client.py on standard input: its checksum, then its text.
    Bytes list;
    for (int c; !isatty(0) && (c = getchar()) != EOF;) list.push_back(c);
    Node root;
    int64_t text = 0;
    const int64_t hole = max<int64_t>(1 << 16, size / bundles);
    for (int i = 0; i < bundles; i++) {
        string path = "Bundles2/" + titles[i] + ".bundle.bin", title = path.substr(path.rfind('/') + 1);
        if (i % 16 == 0 && i / 16 < mixed) {
            Bytes data = bundle(contents[i / 16]);
            text += contents[i / 16].size();
            place(root, path).at = file(title, &data, data.size());
        } else {
            place(root, path).at = file(title, nullptr, hole / 2 + rnd(hole));
        }
    }
    place(root, "Bundles2/_.index.bin").at = file("_.index.bin", &whole, whole.size());
    if (list.size() > 32) {
        Bytes data(list.begin() + 32, list.end());
        place(root, "gateway_list.txt").at = file("gateway_list.txt", &data, data.size(), &list[0]);
    }
    for (int i = 0; i < 300; i++) {
        string title = word() + to_string(i) + ".bank";
        place(root, "FMOD/Desktop/" + title).at = file(title, nullptr, 1 << 20);
    }
    int64_t top = folder("", root), last = used;
    Bytes b = head("FREE", 16);
    put<uint64_t>(b, 0), write(b, last), used += b.size();
    b = head("GGPK", 28);
    put<uint32_t>(b, 3), put<uint64_t>(b, top), put<uint64_t>(b, last), write(b, 0);
    if (fsync(out) || close(out)) return perror("close"), 2;
    printf("%zu files, %d of them packed with %lld MB of text, in %d bundles and %d folders. Index of %zu MB, archive of %.1f GB\n",
        all.size(), made, (long long)text >> 20, bundles, folderCount, whole.size() >> 20, used / 1073741824.);
    return 0;
}
