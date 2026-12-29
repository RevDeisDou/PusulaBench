"""Report foreground app CPU time from the latest complete debug run."""
import re, sys, subprocess, json
from pathlib import Path
log = subprocess.check_output([sys.argv[1],'-s',sys.argv[2],'shell','logcat -d -s PusulaPhase:I'],encoding='utf8',errors='replace')
marks = re.findall(r'PusulaPhase:\s+(\d+) ([01]\.\d) (\d+) (\d+)', log)[-3:]
assert [p for _,p,_,_ in marks] == ['0.0','0.5','1.0'], marks
assert len({s for s,_,_,_ in marks}) == 1
data = []
for (_,p,a,b),(_,q,c,d) in zip(marks,marks[1:]):
    elapsed, cpu = int(c)-int(a), int(d)-int(b)
    data.append(dict(start=p,end=q,elapsed_ms=elapsed,cpu_ms=cpu,cores=round(cpu/elapsed,3)))
print(data)
out = Path('build/load')
out.mkdir(exist_ok=True, parents=True)
(out/('foreground-'+marks[0][0]+'.json')).write_text(json.dumps(data,indent=2))

