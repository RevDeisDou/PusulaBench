"""Run with the debug and test APKs installed: python tools/load.py ADB SERIAL"""
import subprocess, sys, re, json, pathlib
adb = [sys.argv[1], '-s', sys.argv[2], 'shell']
def shell(cmd):
    return subprocess.check_output(adb+[cmd], encoding='utf8', errors='replace')
# Uptime uses the same boot clock as elapsedRealtime.
cmd = """while true; do
cat /proc/uptime
head -9 /proc/stat
cat /sys/devices/system/cpu/cpufreq/policy*/scaling_cur_freq
cat /sys/devices/system/cpu/cpufreq/policy*/scaling_max_freq
sleep 0.25
done"""
out = pathlib.Path('build/load')
out.mkdir(parents=True,exist_ok=True)
with (out/'stat.txt').open('wb') as f:
    sampler = subprocess.Popen(adb+[cmd],stdout=f)
    try:
        msg = shell('am instrument -w -e class dev.pusula.bench.CpuLoadTest dev.pusula.bench.test/androidx.test.runner.AndroidJUnitRunner')
        print(msg)
        assert 'OK (1 test)' in msg
    finally:
        sampler.terminate()
        sampler.wait()
log = shell('logcat -d -s PusulaLoad:I')
marks = re.findall(r'sample (-?\d+) (\d+) (\d+)',log)[-62:]
assert [int(x[0]) for x in marks] == list(range(-1,61))
(out/'marks.json').write_text(json.dumps(marks))
print(log.splitlines()[-1])

