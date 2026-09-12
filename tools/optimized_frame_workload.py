"""External-ADB frame windows for the optimized free-run UI; no app internals."""
import re,time

def measure(u, repetitions):
    package=u.adb('shell','dumpsys','package','dev.wilson.pacewatch').decode()
    flags=re.search(r'pkgFlags=\[([^]]*)\]',package)[1]
    assert 'DEBUGGABLE' not in flags, 'Release-only measurement'
    size=u.adb('shell','wm','size').decode();width,height=map(int,re.findall(r'(\d+)x(\d+)',size)[-1])
    renderer=next((s for s in u.adb('shell','dumpsys','SurfaceFlinger').decode().splitlines() if s.startswith('GLES:')),'Unavailable')
    def swipe(up,full=False):
        top=int(height*(.10 if full else .25));bottom=int(height*(.70 if full else .65))
        u.adb('shell','input','swipe',str(width//2),str(bottom if up else top),str(width//2),str(top if up else bottom),'400')
    def settle(label,other,up):
        for _ in range(6):
            swipe(up,True);previous=None;stable=0
            for _ in range(6):
                nodes=list(u.hierarchy().iter('node'))
                bounds=next((n.get('bounds') for n in nodes if n.get('text')==label),None)
                if bounds is not None and bounds==previous and not any(n.get('text')==other for n in nodes):stable+=1
                else:stable=0
                if stable>=3:return
                previous=bounds
        raise AssertionError('Page did not settle: '+label)
    settle('RUN TOTALS','Pause',True);settle('RUN AVERAGE','RUN TOTALS',False)
    for _ in range(2):swipe(True);swipe(False)
    runs=[]
    for number in range(1,repetitions+1):
        u.adb('shell','dumpsys','gfxinfo','dev.wilson.pacewatch','reset')
        for _ in range(10):swipe(True);swipe(False)
        raw=u.adb('shell','dumpsys','gfxinfo','dev.wilson.pacewatch','framestats').decode()
        (u.OUT/f'frames-{number}.txt').write_text(raw)
        frames=int(re.search(r'^Total frames rendered:\s*(\d+)',raw,re.M)[1])
        janky=int(re.search(r'^Janky frames:\s*(\d+)',raw,re.M)[1])
        p95=int(re.search(r'^95th percentile:\s*(\d+)ms',raw,re.M)[1])
        result={'frames':frames,'jankPercent':janky*100/max(1,frames),'p95Ms':p95}
        runs.append(result);print(f'Optimized frame window {number}: {result}',flush=True)
    return {'passed':all(r['frames']>=100 and r['jankPercent']<=10 and r['p95Ms']<=34 for r in runs),'runs':runs,'packageFlags':flags.strip(),'renderer':renderer,'size':size.strip(),'budgets':{'minimumFrames':100,'jankPercent':10,'p95Ms':34},'scope':'External ADB free-run gestures, live native emulator recording, optimized release. Same gesture geometry/duration and budgets as earlier probe, different host orchestration and free-run content; not a controlled comparison to instrumented section runs.'}
