"""Resume a desktop read-back from an existing export, without issuing another export operation."""
import argparse
import base64
import ctypes
from hashlib import sha256
import json
import os
from pathlib import Path
import threading

import win32gui
import win32ui
from PIL import Image

from full_archive_design_cases import CASES, SOURCES, ROOT, run, write_tsv


def capture(hwnd, output):
    left,top,right,bottom=win32gui.GetWindowRect(hwnd)
    size=right-left,bottom-top
    wc=win32gui.GetWindowDC(hwnd)
    dc=win32ui.CreateDCFromHandle(wc)
    memory=dc.CreateCompatibleDC()
    bitmap=win32ui.CreateBitmap()
    try:
        bitmap.CreateCompatibleBitmap(dc,*size)
        memory.SelectObject(bitmap)
        if not ctypes.windll.user32.PrintWindow(hwnd,memory.GetSafeHdc(),2):
            raise OSError('PrintWindow failed')
        image=Image.frombuffer('RGB',size,bitmap.GetBitmapBits(True),'raw','BGRX',0,1).copy()
        if all(lo==hi for lo,hi in image.getextrema()):raise ValueError('Window capture was blank')
        image.save(output)
        return dict(physical_width=size[0],physical_height=size[1],window_dpi=ctypes.windll.user32.GetDpiForWindow(hwnd))
    finally:
        memory.DeleteDC()
        dc.DeleteDC()
        win32gui.ReleaseDC(hwnd,wc)
        win32gui.DeleteObject(bitmap.GetHandle())


def observe(archive, visible, cases, pictures, stopped, found):
    user=ctypes.windll.user32
    user.SetThreadDpiAwarenessContext(ctypes.c_void_p(-4))
    title='PVF Studio — '+str(archive.resolve())
    while not stopped.is_set() and len(found)<len(cases):
        hwnd=win32gui.FindWindow(None,title)
        if hwnd and visible.exists():
            text=visible.read_text(encoding='utf8')
            for i,c in enumerate(cases,1):
                if c.path in found:continue
                for l in text.splitlines():
                    a=l.split('\t')
                    if len(a)==7 and a[:5]==[c.panel,c.path,c.view,str(c.row),str(c.col)] and base64.b64decode(a[6]).decode('utf8')==c.after:
                        img=f'{i:02d}-{c.panel}.png'
                        data=capture(hwnd,pictures/img)
                        found[c.path]=dict(image=img,field=base64.b64decode(a[5]).decode('utf8'),value=c.after,**data)
                        break
        stopped.wait(.035)


def inspect(root, product, digest):
    source=SOURCES['DNFS1C2']
    cases=[c for c,*_ in CASES['DNFS1C2']]
    work=root/(digest[:8].lower()+'-DNFS1C2')
    results=work/'smoke-results'
    archive=results/'edited.pvf'
    target=work/'readonly-reopen'
    if not archive.is_file() or target.exists():raise ValueError('Need the existing export and a fresh read-only inspection directory')
    stamp=sha256((product/'app/lib/pvf-studio.jar').read_bytes()).hexdigest()
    if stamp!=digest.lower():raise ValueError('Wrong frozen desktop JAR')
    pictures=results/'reopened-panels'
    pictures.mkdir(exist_ok=True)
    visible=target/'smoke-results/visible-cells.tsv'
    observations={}
    stopped=threading.Event()
    monitor=threading.Thread(target=observe,args=(archive,visible,cases,pictures,stopped,observations),daemon=True)
    def write(_,path):
        write_tsv([case for case in cases for __ in range(32)],path)
        return -1
    def audit(_,directory):
        if not (directory/'visible-cells.tsv').is_file():raise ValueError('Missing desktop observations')
    os.environ['JAVA_TOOL_OPTIONS']=(os.environ.get('JAVA_TOOL_OPTIONS','')+' -Dsun.java2d.uiScale=1.25').strip()
    monitor.start()
    try:run(product/'app',target,'smoke',archive,resource_design=True,resource_suite=(write,audit))
    finally:stopped.set();monitor.join()
    if set(observations)!=set(c.path for c in cases):raise ValueError('Missing desktop screenshot or decoded value: '+repr(observations))
    if json.loads((target/'smoke-results/program.json').read_text('utf8'))['sha256']!=stamp:raise ValueError('Read-only desktop hash mismatch')
    original=json.loads((root/'originals.json').read_text('utf8'))['archives']['DNFS1C2']
    wire=json.loads((results/'whole-archive-wire.json').read_text('utf8'))
    if (wire['input_sha256']!=original['sha256'] or wire['entries_checked']!=original['entries']
            or wire['changed_entries']!=2 or sha256(archive.read_bytes()).hexdigest()!=wire['output_sha256']):
        raise ValueError('Existing export and original verification do not agree')
    if 'ResourceDesignSmoke.close' not in (work/'smoke.log').read_text('utf8',errors='replace'):
        raise ValueError('The original run did not reach its post-export close')
    draft=next((results/'source-drafts').glob('*/workspace.properties')).parent
    for r in original['fields']:
        data=observations[r['path']]
        if not any(sha256(p.read_bytes()).hexdigest()==r['expected_body_sha256'] for p in draft.glob('*.bin')):
            raise ValueError('Original desktop draft changed '+r['path'])
        r.update(screenshot='reopened-panels/'+data['image'],field=data['field'],undo_redo_exercised=True,
                 undo_observed=r['before'],redo_observed=r['after'],draft=r['after'],reopened=data['value'])
    report=dict(original_archive=str(source.resolve()),original_sha256=original['sha256'],product_sha256=stamp,
                container_verification=wire,changed_paths=[c.path for c in cases],cases=original['fields'],
                desktop_evidence=dict(original_pipeline='Production GUI checked undo, redo and reopened drafts before producing the original export',
                    interruption='20-second timeout closing draft window after export',fresh_reopen=str(visible),scope='Read-only cold startup of the existing PVF'))
    (results/'program.json').write_bytes((target/'smoke-results/program.json').read_bytes())
    (results/'whole-archive-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    (results/'display-scale.json').write_text(json.dumps(dict(requested_scale=1.25,logical_frame=[1100,780],captured_windows=observations),
                                                         ensure_ascii=False,indent=2),encoding='utf8')
    print('Read-only fresh desktop verified',len(observations),'fields and native captures',flush=True)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('root',type=Path)
    p.add_argument('product',type=Path)
    p.add_argument('digest')
    a=p.parse_args()
    inspect(a.root.resolve(),a.product.resolve(),a.digest)
