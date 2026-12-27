"""Inspect original non-CP949 B0 names against their same-ID peers; write reviewable bytes, readings and failure signatures."""
import argparse
from collections import Counter,defaultdict
import csv
import json
import re
import struct
from pathlib import Path
from list_resource_acceptance import ROOT,digest,sources
from verify_pvf import Archive

NAMES=re.compile(r'(?:skillname[0-9]+|(?:npc|monster|item|aicharacter|passiveobject)name)\.lst')
CODECS=('cp949','cp950','big5','gbk','utf8')
CHINESE_TERMS=('魔法','地下城','技能','怪物','商人','冒險','冒险','剑士','劍士','职业','職業','裝備','装备','槍手','枪手',
               '武器','任务','任務','守護','攻擊','攻击','防禦','防御','力量','手套','皮革','精靈','精灵','怪獸','怪兽')

def decode(b,cs):
    try:
        v=b.decode(cs)
        return v if v.encode(cs)==b else None
    except UnicodeError:return None

def read(game):
    path,sha=sources()[game];archive=Archive.read(path)
    if digest(archive.data)!=sha:raise ValueError(f'Original SHA differs for {game}')
    entries={e.path:e for e in archive.entries}
    table=archive.plaintext(entries['stringtable.bin']) if 'stringtable.bin' in entries else None
    result={}
    for p,e in entries.items():
        if not NAMES.fullmatch(p):continue
        body=archive.plaintext(e)
        if body.startswith(b'\xb0\xd0'):
            pairs=struct.iter_unpack('<BiBi',body[2:])
            for row,(name_tag,slot,id_tag,id_) in enumerate(pairs):
                if (name_tag,id_tag)!=(7,2):raise ValueError(p)
                lo,hi=struct.unpack_from('<II',table,4+slot*4)
                result[p,row,id_]=(slot,table[4+lo:4+hi])
        else:
            for row,m in enumerate(re.finditer(rb'(?m)^\s*\x60([^\x60\r\n]*)\x60[ \t]+(-?\d+)',body)):
                result[p,row,int(m.group(2))]=(-1,m.group(1))
    return result

def signatures(b):
    start=0;errors=[]
    while start<len(b):
        try:b[start:].decode('cp949');break
        except UnicodeDecodeError as err:
            i=start+err.start
            errors.append(('truncated-' if 'incomplete' in err.reason else 'illegal-')+b[i:i+2].hex().upper())
            start+=err.end
    return errors or ['non-roundtrip']

def check_glyph_conversion(root):
    """Compare a proposed CP950 glyph normalization with the unmodified same-ID names."""
    import ctypes
    api=ctypes.windll.kernel32.LCMapStringEx
    def convert(text,flags):
        out=ctypes.create_unicode_buffer(4*len(text)+16)
        n=api('zh-TW',flags,text,len(text),out,len(out),None,None,0)
        if n<1:raise OSError(ctypes.get_last_error())
        return out[:n]
    counts=Counter()
    with (root/'slots.tsv').open(encoding='utf8') as f:
        for row in csv.DictReader(f,delimiter='\t'):
            raw=bytes.fromhex(row['raw_hex'])
            try:guess=convert(row['cp950'],0x04000000).encode('cp950').decode('cp949')
            except UnicodeError:continue
            counts['decoded_candidates']+=1
            if guess in [row['DOF86'],row['Level100'],*row['C2_same_id'].split(' / ')]:
                counts['matches_peer']+=1
                try:restored=convert(guess.encode('cp949').decode('cp950'),0x02000000).encode('cp950')==raw
                except UnicodeError:restored=False
                counts['matches_peer_and_roundtrips']+=restored
    (root/'charset-variants.json').write_text(json.dumps(counts,indent=2),encoding='utf8')
    print(dict(counts))

def main(root):
    root=root.resolve()
    if root.exists() or not root.is_relative_to(ROOT/'build'):raise ValueError('Use a fresh worktree build directory')
    root.mkdir(parents=True)
    c2by=defaultdict(set)
    for (p,_,i),(_,b) in read('DNFS1C2').items():c2by[p,i].add(b)
    old=read('70S2');dof=read('DOF86');later=read('Level100')
    counts=Counter(); examples={};all_sigs=Counter();different=defaultdict(set)
    with (root/'slots.tsv').open('x',encoding='utf-8',newline='') as stream:
        out=csv.writer(stream,delimiter='\t')
        out.writerow(['path','record','id','slot','raw_hex','errors',*CODECS[1:],'DOF86','Level100','C2_same_id','controls','candidates'])
        for key,(slot,raw) in old.items():
            if decode(raw,'cp949') is not None:continue
            p,row,id_=key;counts['invalid_records']+=1
            b86=dof[key][1];b100=later[key][1]
            k86=decode(b86,'cp949');k100=decode(b100,'cp949')
            if k86 is None or k100 is None:raise ValueError(f'Invalid comparison {key}')
            counts['same_id_and_row_in_86_100']+=1
            counts['same_name_in_86_100']+=k86==k100
            peers=c2by[p,id_];counts['C2_same_name_as_86']+=b86 in peers
            names=[decode(raw,k) for k in CODECS[1:]]
            for cs,s in zip(CODECS[1:],names):
                counts['valid_'+cs]+=s is not None
                counts['exact_peer_'+cs]+=s==k86 or s==k100 or (s is not None and any(s==decode(b,'cp949') for b in peers))
            candidates=[cs for cs,s in zip(CODECS[1:],names) if s is not None and any(t in s for t in CHINESE_TERMS)]
            counts['translation_terms_candidates']+=bool(candidates)
            sigs=signatures(raw);all_sigs.update(sigs)
            for sig in sigs:examples.setdefault(sig,dict(path=p,row=row,id=id_,slot=slot,hex=raw.hex(' ').upper(),peer=k86))
            counts['contains_3f']+=b'?' in raw
            controls=[f'{v:02X}' for v in raw if v<32 or v==127];counts['contains_controls']+=bool(controls)
            counts['contains_truncated_sequence']+=any(s.startswith('truncated-') for s in sigs)
            different[raw].add(k86)
            out.writerow([p,row,id_,slot,raw.hex(' ').upper(),','.join(sigs),*(v if v is not None else '<invalid>' for v in names),k86,k100,
                          ' / '.join(sorted(decode(b,'cp949') or '' for b in peers)),','.join(controls),','.join(candidates)])
    counts['distinct_bad_spellings']=len(different)
    counts['identical_source_bytes_distinct_same_id_peers']=sum(len(names)>1 for names in different.values())
    findings=dict(counts=dict(counts),signatures={s:dict(count=n,example=examples[s])for s,n in all_sigs.most_common()},
                  collisions=[dict(raw=b.hex(' ').upper(),names=sorted(names))for b,names in different.items() if len(names)>1])
    (root/'summary.json').write_text(json.dumps(findings,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps(counts,ensure_ascii=False),len(all_sigs),'error signatures',flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--output',type=Path,required=True)
    p.add_argument('--check-glyph-conversion',action='store_true',help='On Windows, check CP950 glyph conversion against an existing slot report')
    args=p.parse_args()
    if args.check_glyph_conversion:check_glyph_conversion(args.output)
    else:main(args.output)
