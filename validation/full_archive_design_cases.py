"""Read two original archives in the desktop, export each once, and verify every entry independently."""
import argparse
import csv
from hashlib import sha256
import json
import os
from pathlib import Path
from shutil import disk_usage
import struct
import threading

from original_panel_suite import Case, run, write_tsv
from remaining_variant_cases import ROOT, inventory
from verify_pvf import Archive, verify


SOURCES = {'ACT1':Path('G:/Game/DNF_ACT1/DFLegacy/DNF2008/Script.pvf'),
           'DNFS1C2':Path('F:/DNFS1C2/Script.pvf')}
CASES = {
    'ACT1': [(Case('etc-gm-roster','etc/gmlist.etc',0,1,'','test'),7,b'',b'\r\n`test`\r\n'),
             (Case('tile','map/stormpass/tile/emptytile.til',0,0,'2','1'),52,b'2',b'1')],
    'DNFS1C2': [(Case('etc-material-npcs','etc/materialitemwithnpc_real.tbl',0,1,'1','2'),7,b'1',b'2'),
                (Case('image','passiveobject/actionobject/trap/animation/flower_attack.img',0,3,'15','16'),
                 52,bytes.fromhex('0f000000'),bytes.fromhex('10000000'))],
}


def targets(archive, sample):
    entries={entry.path:entry for entry in archive.entries}
    changes, declared={},[]
    for case, offset, before, after in CASES[sample]:
        body=archive.plaintext(entries[case.path])
        if case.panel=='etc-gm-roster' and not body.startswith(b'[first]\r\n[/first]'):
            raise ValueError('Expected the empty first GM roster in the original')
        if body[offset:offset+len(before)]!=before:
            raise ValueError('Unexpected native field at '+case.path)
        changed=body[:offset]+after+body[offset+len(before):]
        changes[case.path]=changed
        declared.append(dict(panel=case.panel,path=case.path,row=case.row,column=case.col,
                             before=case.before,after=case.after,byte_offset=offset,
                             raw_before=before.hex(),raw_after=after.hex(),
                             original_body_sha256=sha256(body).hexdigest(),
                             expected_body_sha256=sha256(changed).hexdigest()))
    return changes,declared


def prepare(output):
    if output.exists() or not output.is_relative_to(ROOT/'build'):
        raise ValueError('Choose a fresh worktree build directory')
    baselines=inventory()
    planned=sum(path.stat().st_size for path in SOURCES.values())
    free=disk_usage(ROOT/'build').free
    if free<planned*2+100*1024**2:
        raise ValueError('Insufficient worktree space for both exports and the exporter temporary file')
    meta={}
    for sample, path in SOURCES.items():
        archive=Archive.read(path)
        digest=sha256(archive.data).hexdigest()
        if digest!=baselines[sample]:
            raise ValueError('Original archive differs from the recorded '+sample+' baseline')
        _,fields=targets(archive,sample)
        meta[sample]=dict(source=str(path.resolve()),sha256=digest,format=archive.format,entries=len(archive.entries),
                          source_bytes=len(archive.data),fields=fields)
        print(sample,archive.format,len(archive.entries),len(archive.data),digest,flush=True)
    output.mkdir()
    plan=dict(archives=meta,output_volume_free=free,source_bytes_total=planned)
    (output/'originals.json').write_text(json.dumps(plan,ensure_ascii=False,indent=2),encoding='utf8')


def observe_windows(paths, stopped, observations):
    import ctypes
    from ctypes import wintypes
    user=ctypes.windll.user32
    user.IsWindowVisible.argtypes=[wintypes.HWND]
    user.GetWindowTextW.argtypes=[wintypes.HWND,wintypes.LPWSTR,ctypes.c_int]
    user.GetWindowRect.argtypes=[wintypes.HWND,ctypes.POINTER(wintypes.RECT)]
    user.GetDpiForWindow.argtypes=[wintypes.HWND]
    user.SetThreadDpiAwarenessContext(ctypes.c_void_p(-4))
    titles={'PVF Studio — '+str(path.resolve()):stage for stage,path in paths.items()}
    callback=ctypes.WINFUNCTYPE(wintypes.BOOL,wintypes.HWND,wintypes.LPARAM)
    @callback
    def read_window(hwnd,_):
        if user.IsWindowVisible(hwnd):
            title=ctypes.create_unicode_buffer(2048)
            user.GetWindowTextW(hwnd,title,len(title))
            stage=titles.get(title.value)
            if stage:
                rect=wintypes.RECT()
                if user.GetWindowRect(hwnd,ctypes.byref(rect)):
                    observations[stage]=dict(title=title.value,physical_width=rect.right-rect.left,
                                             physical_height=rect.bottom-rect.top,window_dpi=user.GetDpiForWindow(hwnd))
        return True
    while not stopped.is_set():
        user.EnumWindows(read_window,0)
        if len(observations)==len(paths):return
        stopped.wait(0.15)


def exercise(root, sample, product, expected_jar):
    plan=json.loads((root/'originals.json').read_text(encoding='utf8'))['archives'][sample]
    source=SOURCES[sample]
    jar=product/'app/lib/pvf-studio.jar'
    if sha256(jar.read_bytes()).hexdigest()!=expected_jar.lower():
        raise ValueError('Frozen desktop JAR digest mismatch')
    with source.open('rb') as f:
        from hashlib import file_digest
        if file_digest(f,'sha256').hexdigest()!=plan['sha256']:raise ValueError('Original archive changed since preparation')
    dest=root/(expected_jar[:8].lower()+'-'+sample)
    if dest.exists() or not dest.is_relative_to(ROOT/'build'):
        raise ValueError('The one-export slot already exists or lies outside the worktree build directory')
    def cases(_,path):
        write_tsv([c for c,*_ in CASES[sample]],path)
        return 8

    def audit(original_path,results):
        original=Archive.read(original_path)
        changed, declared=targets(original,sample)
        if sha256(original.data).hexdigest()!=plan['sha256'] or declared!=plan['fields']:
            raise ValueError('Original source identity or fields changed')
        inspected=verify(original,Archive.read(results/'edited.pvf'),changed)
        if inspected['entries_checked']!=plan['entries'] or inspected['changed_entries']!=len(changed):
            raise ValueError('Whole-archive inventory or allowlist differs')
        expected=[c for c,*_ in CASES[sample]]
        for filename, lines in [
            ('resource-design-history.tsv',[[c.panel,c.path,c.before,c.after] for c in expected]),
            ('resource-design-reopened.tsv',[[c.panel,c.path,c.before,c.after,c.after] for c in expected]),
        ]:
            with (results/filename).open(encoding='utf8',newline='') as f:
                if list(csv.reader(f,delimiter='\t'))!=lines:raise ValueError('Incomplete GUI history: '+filename)
        for i,case in enumerate(declared,1):
            image=f"reopened-panels/{i:02d}-{case['panel']}.png"
            if not (results/image).is_file():raise ValueError('Missing reopened image for '+case['path'])
            case.update(screenshot=image,undo_observed=case['before'],redo_observed=case['after'],
                        undo_redo_exercised=True,draft=case['after'],reopened=case['after'])
        report=dict(original_archive=str(source.resolve()),original_sha256=plan['sha256'],product_sha256=expected_jar.lower(),
                    container_verification=inspected,changed_paths=list(changed),cases=declared)
        (results/'whole-archive-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
        print('Verified original and exported inventories',sample,inspected['entries_checked'],
              'changed',inspected['changed_entries'],'output',inspected['output_sha256'],flush=True)
    if sample!='DNFS1C2':
        run(product/'app',dest,'smoke',source,resource_design=True,resource_suite=(cases,audit))
        return
    old_options=os.environ.get('JAVA_TOOL_OPTIONS')
    os.environ['JAVA_TOOL_OPTIONS']=((old_options or '')+' -Dsun.java2d.uiScale=1.25').strip()
    observed={}
    done=threading.Event()
    results=dest/'smoke-results'
    monitor=threading.Thread(target=observe_windows,args=({'source':source,'export':results/'edited.pvf'},done,observed),daemon=True)
    monitor.start()
    try:
        run(product/'app',dest,'smoke',source,resource_design=True,resource_suite=(cases,audit))
    finally:
        done.set()
        monitor.join()
        if old_options is None:os.environ.pop('JAVA_TOOL_OPTIONS',None)
        else:os.environ['JAVA_TOOL_OPTIONS']=old_options
    pngs={p.name:struct.unpack('>II',p.read_bytes()[16:24]) for p in (results/'reopened-panels').glob('*.png')}
    scale=dict(requested_scale=1.25,windows=observed,reopened_panel_logical_pixel_sizes=pngs)
    if observed.get('export') and pngs:
        w,h=next(iter(pngs.values()))
        scale['observed_physical_to_logical']=[observed['export']['physical_width']/w,observed['export']['physical_height']/h]
    (results/'display-scale.json').write_text(json.dumps(scale,ensure_ascii=False,indent=2),encoding='utf8')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output',type=Path)
    actions=parser.add_subparsers(dest='action',required=True)
    actions.add_parser('prepare')
    play=actions.add_parser('exercise')
    play.add_argument('sample',choices=SOURCES)
    play.add_argument('product',type=Path)
    play.add_argument('jar_sha256')
    args=parser.parse_args()
    if args.action=='prepare':prepare(args.output.resolve())
    else:exercise(args.output.resolve(),args.sample,args.product.resolve(),args.jar_sha256)
