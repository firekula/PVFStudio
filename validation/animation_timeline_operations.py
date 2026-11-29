"""Exercise selected-frame commands on the original 70S2 animation and check the complete B0 records."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import struct

from original_panel_suite import run, write_tsv
from resource_design_audit import Case
from verify_pvf import Archive, verify


def slot(data, i):
    lo, hi = struct.unpack_from('<II', data, 4 + i*4)
    return data[4+lo:4+hi]


def append_slot(data, value):
    count, = struct.unpack_from('<I', data)
    offsets = struct.unpack_from(f'<{count+1}I', data, 4)
    for i in range(count):
        if slot(data, i) == value:
            return data, i
    header = struct.pack('<I', count+1) + struct.pack(f'<{count+2}I',
        *(x+4 for x in offsets), offsets[-1]+4+len(value))
    end = 4+offsets[-1]
    return header+data[4+4*(count+1):end]+value+data[end:], count


def check_action(root, product, attempt, action):
    src = root/'original-entries.pvf'
    original = Archive.read(src)
    entries = {e.path:e for e in original.entries}
    target = 'character/priest/effect/animation/hammerofcontrition/hammer1.ani__'
    data = original.plaintext(entries[target])
    strings = original.plaintext(entries['stringtable.bin'])
    frames = []
    count_at = None
    for offset in range(2,len(data),5):
        tag, i = struct.unpack_from('<Bi',data,offset)
        if tag != 5:
            continue
        name = slot(strings,i)
        if name == b'[FRAME MAX]':
            count_at = offset+5
        if re.fullmatch(rb'\[FRAME[0-9]+\]', name):
            assert int(name[6:-1]) == len(frames)
            frames.append(offset)
    assert len(frames)==20 and struct.unpack_from('<Bi',data,count_at)==(2,20)
    headers=[data[start:start+5] for start in frames]
    bodies=[data[start+5:end] for start,end in zip(frames,frames[1:]+[len(data)])]
    order=list(range(len(frames)))
    changes={}
    if action=='earlier':
        label, selected, observed, before, after = '前移一帧',1,0,'-251','-363'
        order[0],order[1]=1,0
    elif action=='later':
        label, selected, observed, before, after = '后移一帧',0,1,'-363','-251'
        order[0],order[1]=1,0
    elif action=='duplicate':
        label, selected, observed, before, after = '复制所选帧',0,1,'-363','-251'
        order.insert(1,0)
        expanded,new_slot=append_slot(strings,b'[FRAME020]')
        if expanded!=strings:
            changes['stringtable.bin']=expanded
        headers.append(struct.pack('<Bi',5,new_slot))
    else:
        label, selected, observed, before, after = '删除所选帧',1,1,'-363','-294'
        del order[1]
    prefix=bytearray(data[:frames[0]])
    struct.pack_into('<i',prefix,count_at+1,len(order))
    changes[target]=bytes(prefix)+b''.join(headers[k]+bodies[i] for k,i in enumerate(order))
    view=f'帧操作 {label} {selected}'
    item=Case('animation',target,observed,4,before,after,view)
    def cases(_, dest):
        write_tsv([item],dest)
        return 8
    def audit(_, result):
        valid=verify(original,Archive.read(result/'edited.pvf'),changes)
        history=(result/'resource-design-history.tsv').read_text('utf8').strip().split('\t')
        reopened=(result/'resource-design-reopened.tsv').read_text('utf8').strip().split('\t')
        assert history==['animation',target,before,after]
        assert reopened==['animation',target,before,after,after]
        meta=json.loads((root/'source.json').read_text('utf8'))
        record=dict(panel='animation',path=target,view=view,before=before,
                    redo_observed=after,draft=after,reopened=after,undo_redo_exercised=True)
        report=dict(container_verification=valid,cases=[record],original_archive=meta['original_archive'],
                    original_sha256=meta['original_sha256'],product_jar_sha256=sha256((product/'app/lib/pvf-studio.jar').read_bytes()).hexdigest())
        (result/'timeline-operation-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    run(product/'app', root/attempt,'smoke',src,resource_design=True,resource_suite=(cases,audit))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--product',type=Path,required=True)
    p.add_argument('--source-directory',type=Path,required=True)
    p.add_argument('--attempt',required=True)
    p.add_argument('action',choices=['earlier','later','duplicate','remove'])
    a=p.parse_args()
    check_action(a.source_directory.resolve(),a.product.resolve(),a.attempt,a.action)
