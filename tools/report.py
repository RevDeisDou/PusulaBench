"""Xiaomi 17: 8 CPUs, 2 frequency policies. Run from project root."""
import json, pathlib, statistics
out = pathlib.Path('build/load')
marks = {int(k):(int(t),int(c)) for k,t,c in json.loads((out/'marks.json').read_text())}
lines = (out/'stat.txt').read_text().splitlines()
samples = []
for i in range(0,len(lines)-13,14):
    rows = lines[i:i+14]
    assert rows[9].startswith('cpu7 ')
    samples.append((round(float(rows[0].split()[0])*1000),
        [list(map(int,line.split()[1:9])) for line in rows[1:10]],
        [int(f)/1e6 for f in rows[10:14]]))
def report(start,end):
    t0,c0 = marks[start]
    t1,c1 = marks[end]
    group = [s for s in samples if t0 <= s[0] < t1-15]
    loads = []
    for a,b in zip(group[0][1],group[-1][1]):
        diff = [y-x for x,y in zip(a,b)]
        loads.append(round(100*(1-sum(diff[3:5])/sum(diff)),1))
    freq = [[round(f(v),3) for f in (min,statistics.mean,max)] for v in zip(*(s[2] for s in group))]
    return dict(ms=t1-t0,cpu_ms=c1-c0,cores=round((c1-c0)/(t1-t0),3),busy=loads[0],per_cpu=loads[1:],GHz=freq,n=len(group))
results = {k:report(a,b) for k,a,b in [('idle',-1,0),('single',0,30),('multi',30,60),('sort',30,36),('matrix',36,42),('image',42,48),('compression',48,54),('physics',54,60)]}
(out/'report.json').write_text(json.dumps(results,indent=2))
for k,v in results.items(): print(k,v)

