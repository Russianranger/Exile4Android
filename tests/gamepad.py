"""A controller that Android takes for a real one: two sticks, two triggers, a cross and a motor, as on the Thor. It does what
it reads, line by line, for example "BTN_A 1" or "ABS_X -20000", and says when somebody lets it vibrate. Its first line names
its place on this machine. Needs root and python3-evdev."""
import sys
import threading

from evdev import AbsInfo, UInput, ecodes as e

STICK, TRIGGER, CROSS = AbsInfo(0, -32768, 32767, 16, 128, 0), AbsInfo(0, 0, 255, 0, 0, 0), AbsInfo(0, -1, 1, 0, 0, 0)
AXES = dict(ABS_X=STICK, ABS_Y=STICK, ABS_Z=STICK, ABS_RZ=STICK, ABS_GAS=TRIGGER, ABS_BRAKE=TRIGGER, ABS_HAT0X=CROSS, ABS_HAT0Y=CROSS)
BUTTONS = 'A B X Y TL TR TL2 TR2 SELECT START MODE THUMBL THUMBR'.split()
pad = UInput({e.EV_KEY: [e.ecodes['BTN_' + name] for name in BUTTONS], e.EV_ABS: [(e.ecodes[name], range_) for name, range_ in AXES.items()],
              e.EV_FF: [e.FF_RUMBLE]}, name='Controller of a test', vendor=0x1234, product=0x5678, version=1)
print(pad.device.path, flush=True)


def motor():
    for event in pad.read_loop():
        if event.type == e.EV_UINPUT and event.code == e.UI_FF_UPLOAD:
            wish = pad.begin_upload(event.value)
            wish.retval = 0
            force = wish.effect.u.ff_rumble_effect
            print('feels', force.strong_magnitude, force.weak_magnitude, 'for', wish.effect.ff_replay.length, 'ms', flush=True)
            pad.end_upload(wish)
        elif event.type == e.EV_UINPUT and event.code == e.UI_FF_ERASE:
            gone = pad.begin_erase(event.value)
            gone.retval = 0
            pad.end_erase(gone)
        elif event.type == e.EV_FF and event.code < e.FF_RUMBLE:
            print('shakes' if event.value else 'rests', flush=True)


threading.Thread(target=motor, daemon=True).start()
for line in sys.stdin:
    name, value = line.split()
    pad.write(e.EV_KEY if name.startswith('BTN') else e.EV_ABS, e.ecodes[name], int(value))
    pad.syn()
