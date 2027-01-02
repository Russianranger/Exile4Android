#!/system/bin/sh
# Stands in for Wine on the emulator, whose processor cannot run the real one. Notes how it was started, and goes when the
# game has ended. android_game.py writes the lines that the helper beside the real game would write.
cd "${WINEPREFIX%/p}/box" || exit 1
env >around.txt
printf '%s\n' "$*" >asked.new && mv asked.new asked.txt
case $* in
*' play '*)
    rm -f pace
    echo wait >game.status
    while read -r line more <game.status; do
        case $line in end | none) exit 0 ;; esac
        sleep 0.05
        if [ ! -e pace ]; then since= && sleep 0.3 && continue; fi
        # So many pictures in a second, whatever else this machine is doing.
        read -r pace <pace
        now=$EPOCHREALTIME
        now=$((${now%.*} % 100000 * 100 + 1${now#*.} / 10000 - 100))
        count=$(((now - ${since:=$now}) * pace / 100))
        printf "\\$(printf %03o $((count & 255)))\\$(printf %03o $((count >> 8 & 255)))" 1<>meter
    done
    ;;
*) while [ ! -e left ] && ! grep -q -e stage=done -e end= check.txt 2>/dev/null; do sleep 0.3; done ;;
esac
