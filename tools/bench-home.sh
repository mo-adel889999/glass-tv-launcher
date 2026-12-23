#!/bin/zsh
# Measures how smoothly the home screen draws: presses only arrows, never OK.
# Stops if something is playing or Glass TV is not in front.
# Usage: tools/bench-home.sh <tv-ip>:5555 [report-file]
S="${1:?usage: tools/bench-home.sh <tv-ip>:5555 [report-file]}"; O="${2:-$(mktemp)}"; A=(adb -s "$S")
[ "$($A shell 'dumpsys media_session | grep -c state=3,' | tr -d '\r')" = 0 ] || { echo "PLAYING - skipped"; exit 3; }
$A shell 'dumpsys window | grep mCurrentFocus' | grep -q com.mo.glasstv || { echo "Home not in front - skipped"; exit 3; }
# close StandBy and settle on the first card before counting
$A shell 'input keyevent 19; sleep 2; input keyevent 20; sleep 0.3; input keyevent 20; sleep 2; dumpsys gfxinfo com.mo.glasstv reset >/dev/null
for r in 1 2 3; do for k in 22 22 22 22 21 21 21 21 20 22 22 21 21 19; do input keyevent $k; sleep 0.25; done; done
dumpsys gfxinfo com.mo.glasstv framestats' > $O
grep -E "Total frames|Janky|percentile|Slow|Missed" $O
python3 -I - $O <<'P'
import sys,statistics as st
rows=[];h=None
for l in open(sys.argv[1]):
    l=l.strip()
    if l.startswith("Flags,"): h=l.rstrip(",").split(",");continue
    if h and l[:1].isdigit() and l.count(",")>=len(h)-1:
        v=l.rstrip(",").split(",")
        try: d=dict(zip(h,map(int,v)))
        except ValueError: continue
        if d["Flags"]==0: rows.append(d)
def m(a,b):
    x=sorted((r[b]-r[a])/1e6 for r in rows); return f"p50 {st.median(x):.1f}  p90 {x[int(len(x)*.9)]:.1f} ms"
print("frames",len(rows))
if rows:
    for n,a,b in [("wait for UI","IntendedVsync","HandleInputStart"),("input+anim+layout","HandleInputStart","DrawStart"),("record draw","DrawStart","SyncQueued"),("sync/upload","SyncStart","IssueDrawCommandsStart"),("issue GL","IssueDrawCommandsStart","SwapBuffers"),("swap (GPU wait)","SwapBuffers","FrameCompleted"),("TOTAL","IntendedVsync","FrameCompleted")]: print(f"{n:20}",m(a,b))
P
