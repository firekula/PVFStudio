"""Round-trip real ETC fixtures in the desktop. Native expectations use fixed offsets independently of the UI."""
import argparse
import hashlib
import json
import struct
import sys
from pathlib import Path

from resource_design_audit import Case, archive_bytes
from verify_pvf import Archive, verify
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))
from check_product import run


def cases(sample):
    rows = Path(__file__).with_suffix('.tsv').read_text(encoding='utf-8').split('\n')
    result = []
    for line in rows:
        if not line:
            continue
        version, panel, path, row, col, before, after, method, offset, *view = line.split('\t')
        if sample == version:
            result.append((Case(panel, path, int(row), int(col), before, after,*view), (method, int(offset))))
    return result


def table_targets(body):
    required = {b'test', b'[level]', b'[/level]', b'1',b'[schedule]',b'[/schedule]',
                b'2011-05-31 00:00:00',b'2030-12-31 23:59:59',b'SAT',b'20:00:00',b'20:59:59'}
    table = {}
    count = struct.unpack_from('<I',body)[0]
    for index in range(count):
        a,b = struct.unpack_from('<II',body,4+4*index)
        value = body[4+a:4+b]
        if value in required:
            table.setdefault(value,index)
    return table


def schedule_slots(body, slots):
    """Extend only absent original slots, preserving all prior strings, unused bytes, and the table trailer."""
    count=struct.unpack_from('<I',body)[0]
    bounds=list(struct.unpack_from(f'<{count+1}I',body,4))
    new=[]
    for word in (b'[schedule]',b'2011-05-31 00:00:00',b'2030-12-31 23:59:59',
                 b'SAT',b'20:00:00',b'20:59:59',b'[/schedule]'):
        if word not in slots:
            slots[word]=count+len(new)
            new.append(word)
    if not new:
        return body
    tail=4+bounds[-1]
    adjusted=[x+4*len(new) for x in bounds]
    for word in new:
        adjusted.append(adjusted[-1]+len(word))
    return (struct.pack('<I',count+len(new))+struct.pack(f'<{len(adjusted)}I',*adjusted)
            +body[4+4*(count+1):tail]+b''.join(new)+body[tail:])


def expected(case, probe, body, table, sample):
    method, offset = probe
    if method == 'text' or method.startswith('add-') and not body.startswith(b'\xb0\xd0'):
        encoding = 'cp949' if sample == 'DNF_Single' else 'gbk'
        before, after = case.before.encode(encoding), case.after.encode(encoding)
        if method.startswith('add-'):
            # The editor inserts immediately following the first heading, retaining the file's original line endings.
            offset = body.index(b']')+1
            nl = b'\r\n' if b'\r\n' in body else b'\n'
            after = nl + b'`' + after + b'`' + nl
        assert body[offset:offset+len(before)] == before, case.path
        return body[:offset] + after + body[offset+len(before):]
    assert body[:2] == b'\xb0\xd0', case.path
    start = 2 + 5*offset
    if method == 'heading':
        assert body == b'\xb0\xd0'
        extra = b''.join(struct.pack('<Bi',5,table[tag]) for tag in (b'[level]',b'[/level]'))
        return body + extra
    if method.startswith('add-'):
        words = [(7, table[case.after.encode('ascii')])] if method == 'add-string' else [(2,int(case.after))]
        if case.path == 'etc/growthpowerrewardbuff.etc':
            words += [(2,40),(2,59)]
        if case.path == 'etc/chn_servercheckschedule.etc':
            words = [(5,table[b'[schedule]']),*words,(2,3),(2,1)]
            for text in (b'2011-05-31 00:00:00',b'2030-12-31 23:59:59',b'SAT',b'20:00:00',b'20:59:59'):
                words.append((7,table[text]))
            words.append((5,table[b'[/schedule]']))
        return body[:start] + b''.join(struct.pack('<Bi',*word) for word in words) + body[start:]
    native, old = struct.unpack_from('<Bi',body,start)
    if method == 'int':
        assert native == 2 and old == int(case.before), case.path
        encoded = struct.pack('<i',int(case.after))
    elif method == 'float':
        assert native == 4 and struct.pack('<f',float(case.before.rstrip('f'))) == body[start+1:start+5], case.path
        encoded = struct.pack('<f',float(case.after.rstrip('f')))
    elif method == 'string':
        assert native == 7, case.path
        encoded = struct.pack('<i',table[case.after.encode('ascii')])
    else:
        raise ValueError(method)
    return body[:start+1] + encoded + body[start+5:]


def legacy_fixture(source, paths):
    header = bytearray(source.data[:32])
    struct.pack_into('<III',header,8,1028*len(paths),len(paths),len(paths))
    tree, blocks = bytearray(), bytearray()
    for entry in source.entries:
        if entry.path not in paths:
            continue
        start = len(header) + 1028*len(paths) + len(blocks)
        tree.extend(entry.raw_path + struct.pack('<I',start))
        blocks.extend(struct.pack('<6I',1,1,start,entry.length,entry.length,start))
        blocks.extend(source.ciphertext(entry))
    return bytes(header+tree+blocks)


def execute(product, root, sample, archive, start, stop):
    source = Archive.read(archive)
    selected = cases(sample)[start:stop]
    if not selected:
        raise ValueError('No selected scenarios')
    entries = {e.path:e for e in source.entries}
    root.mkdir(parents=True,exist_ok=False)
    source_hash = hashlib.sha256(source.data).hexdigest()
    before = {case.path:source.plaintext(entries[case.path]) for case,_ in selected}
    if any(body.startswith(b'\xb0\xd0') for body in before.values()):
        before['stringtable.bin'] = source.plaintext(entries['stringtable.bin'])
    table = table_targets(before['stringtable.bin']) if 'stringtable.bin' in before else {}
    changed_table=None
    if any(c.path=='etc/chn_servercheckschedule.etc' and method=='add-int' for c,(method,_) in selected):
        changed_table=schedule_slots(before['stringtable.bin'],table)
    after = {case.path:expected(case,probe,before[case.path],table,sample) for case,probe in selected}
    fixture = root/'original-etc.pvf'
    raw = legacy_fixture(source, before) if source.format=='LEGACY' else archive_bytes(before,source.format=='UUID')
    fixture.write_bytes(raw)
    del raw, source, entries

    def scenarios(_, target):
        with target.open('x',encoding='utf-8',newline='\n') as file:
            for case,_ in selected:
                print(case.panel,case.path,case.row,case.col,case.before,case.after,case.view,sep='\t',file=file)
        return 10

    def audit(original, results):
        failed = results/'resource-design-failures.tsv'
        failures = failed.read_text(encoding='utf-8').splitlines() if failed.exists() else []
        accepted = [case for case,_ in selected if not any(line.split('\t')[1]==case.path for line in failures)]
        observed = (results/'resource-design-reopened.tsv').read_text(encoding='utf-8').split('\n')
        history = (results/'resource-design-history.tsv').read_text(encoding='utf-8').split('\n')
        for i,case in enumerate(accepted):
            assert observed[i].split('\t') == [case.panel,case.path,case.before,case.after,case.after], case.path
            assert history[i].split('\t') == [case.panel,case.path,case.before,case.after], case.path
            assert (results/'reopened-panels'/f'{i+1:02d}-{case.panel}.png').is_file(), case.path
        allowed={c.path:after[c.path] for c in accepted}
        if changed_table is not None and any(c.path=='etc/chn_servercheckschedule.etc' for c in accepted):
            allowed['stringtable.bin']=changed_table
        check = verify(Archive.read(original),Archive.read(results/'edited.pvf'),allowed)
        with archive.open('rb') as stream:
            assert hashlib.file_digest(stream,'sha256').hexdigest()==source_hash
        report = dict(original=str(archive),sha256=source_hash, verification=check, failures=failures,
                      cases=[dict(panel=c.panel,path=c.path,before=c.before,after=c.after,
                                  body_sha256=hashlib.sha256(before[c.path]).hexdigest(),
                                  exported_body_sha256=hashlib.sha256(after[c.path]).hexdigest()) for c in accepted])
        (results/'remaining-etc-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
        if failures:
            raise ValueError(f'{len(failures)} GUI cases failed: {failed}')
    run(product/'app',root,'smoke',fixture,resource_design=True,resource_suite=(scenarios,audit))


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--product',type=Path,required=True)
    ap.add_argument('--output',type=Path,required=True)
    ap.add_argument('--sample',required=True)
    ap.add_argument('--archive',type=Path,required=True)
    ap.add_argument('--start',type=int,default=0)
    ap.add_argument('--stop',type=int)
    args=ap.parse_args()
    if not args.output.resolve().is_relative_to(ROOT/'build'):
        ap.error('Place GUI artifacts under this worktree build directory')
    execute(args.product.resolve(),args.output.resolve(),args.sample,args.archive.resolve(),args.start,args.stop)
