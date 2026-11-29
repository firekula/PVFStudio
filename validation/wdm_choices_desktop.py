"""Exercise native WDM link pickers on a complete C2 PVF and a path-preserving excerpt of DOF86."""
import argparse
import hashlib
import json
import re
import shutil
import struct
import subprocess
from pathlib import Path

from resource_design_audit import archive_bytes
from verify_pvf import Archive, verify
from remaining_variant_cases import inventory

ROOT = Path(__file__).resolve().parents[1]
C2 = 'worldmap/behemoth.wdm'
S86 = 'worldmap/lufthafen.wdm'
CASES = {
    'DNFS1C2': [
        (C2, '', '@地下城 ID', '神殿外围/21', '树精丛林/22'),
        (C2, '', '@所需任务 ID', '无需任务/-1', '向天帷巨兽进军/21'),
        (C2, '', '@深渊任务 ID', '唤醒深渊怪物 - 天帷巨兽/2602', '调查GBL神殿/22'),
        (C2, '原生区段 [dungeon] · 1', '3', '无需任务/-1', '调查GBL神殿/22'),
    ],
    'DOF86': [
        (S86, '', '@地下城 ID', '列車上的海賊/86', '奪回西部線/87'),
        (S86, '', '@所需任务 ID', '无需任务/-1', '向暗黑城進軍/21'),
        (S86, '原生区段 [in progress] · 1', '0', '尋找叛徒/148', '完美的演技/149'),
    ],
}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def binary_fixture(archive, entries):
    def body(path):
        return archive.plaintext(entries[path])

    pool = body('stringtable.bin')

    def slot(idx):
        begin, end = struct.unpack_from('<II', pool, 4 + idx * 4)
        return pool[4 + begin:4 + end]

    def index(path):
        records = list(struct.iter_unpack('<Bi', body(path)[2:]))
        return {num: slot(word).decode('ascii').lower().replace('\\', '/') for (a, num), (b, word) in
                zip(records[::2], records[1::2]) if a == 2 and b == 7}

    paths = {S86, 'dungeon/dungeon.lst', 'n_quest/quest.lst', 'n_string.lst', 'stringtable.bin'}
    for root, ids in [('dungeon', (86, 87)), ('n_quest', (21, 148, 149))]:
        catalog = index(root + '/' + ('dungeon.lst' if root == 'dungeon' else 'quest.lst'))
        paths.update(root + '/' + catalog[num] for num in ids)
    locales = index('n_string.lst')
    paths.update(locales[num] for num in (2, 11))
    target = bytearray(body(S86))
    records = list(struct.iter_unpack('<Bi', target[2:]))
    def heading(name):
        return next(i for i, (kind, n) in enumerate(records) if kind == 5 and slot(n) == name)
    starts = heading(b'[dungeon]'), heading(b'[in progress]')
    for pos, old, new in [(starts[0]+1,86,87),(starts[0]+2,-1,21),(starts[1]+1,148,149)]:
        if records[pos] != (2,old):
            raise ValueError('Unexpected B0 reference in original')
        struct.pack_into('<i',target,3+pos*5,new)
    return {p:body(p) for p in sorted(paths)}, bytes(target)


def execute(product, dest, source, sample):
    args = CASES[sample]
    original_sha = inventory()[sample]
    original = Archive.read(source)
    if digest(original.data) != original_sha:
        raise ValueError('Original PVF SHA-256 differs from inventory')
    entries = {e.path:e for e in original.entries}
    path = args[0][0]
    before = original.plaintext(entries[path])
    if sample == 'DNFS1C2':
        fixture = source
        matches = list(re.finditer(rb'(?m)^(21|22)([ \t]+)(-1)(?=[ \t\r\n/]|$)',before))
        if [m.group(1) for m in matches] != [b'21',b'22']:
            raise ValueError('Unexpected worldmap plaintext')
        expected = bytearray(before)
        for match, dungeon, quest in reversed(list(zip(matches,(b'22',b'22'),(b'21',b'22')))):
            expected[match.start(1):match.end(3)] = dungeon + match.group(2) + quest
        marker=b'[hell quest]\r\n2602\r\n[/hell quest]'
        if expected.count(marker)!=1:
            raise ValueError('Unexpected original hell quest field')
        expected = bytes(expected).replace(marker,marker.replace(b'2602',b'22'))
    else:
        parts, expected = binary_fixture(original, entries)
        fixture = dest.parent/'dof86-original-wdm.pvf'
        body = archive_bytes(parts,True)
        if fixture.exists():
            if digest(fixture.read_bytes()) != digest(body):
                raise ValueError('Existing excerpt differs from these original entries')
        else:
            fixture.write_bytes(body)
    del original
    if shutil.disk_usage(dest.parent).free < fixture.stat().st_size*3 + 800_000_000:
        raise ValueError('Insufficient disk space for independent desktop export')
    dest.mkdir()
    cases_file = dest/'wdm-cases.tsv'
    cases_file.write_text(''.join('\t'.join(row)+'\n' for row in args),encoding='utf8')
    app=product/'app'
    config=dest/'config'
    config.mkdir()
    jar=app/'lib/pvf-studio.jar'
    jar_hash=digest(jar.read_bytes())
    output=dest/'results'
    cmd=[str(app/'jbr/bin/java.exe'),f'@{app/"bin/pvf-studio.vmoptions"}',f'-Xbootclasspath/a:{app/"lib/nio-fs.jar"}',
         f'-Dpvf.studio.home={app}',f'-Didea.config.path={config}',f'-Didea.system.path={dest/"system"}',
         f'-Didea.log.path={dest/"log"}',f'-Didea.plugins.path={dest/"plugins"}','-Didea.is.integration.test=true',
         '-Dpvf.smoke.wdmChoices=true',f'-Dpvf.smoke.wdmCases={cases_file}','-cp',
         f'{app/"lib/platform-loader.jar"};{jar}','studio.pvf.product.PvfStudioMain','--smoke',str(fixture),str(output)]
    with (dest/'desktop.log').open('w',encoding='utf8') as log:
        subprocess.run(cmd,stdout=log,stderr=subprocess.STDOUT,timeout=300,check=True)
    if 'PVF_STUDIO_WDM_CHOICES_OK' not in (dest/'desktop.log').read_text('utf8',errors='replace'):
        raise ValueError('Desktop did not finish')
    observed=[row.split('\t') for row in (output/'wdm-controls.tsv').read_text('utf8').splitlines()]
    if observed != [list(row)+[row[-1]] for row in args]:
        raise ValueError('Desktop observations differ from expected localized names and IDs')
    if digest(jar.read_bytes()) != jar_hash:
        raise ValueError('Product changed during verification')
    result=verify(Archive.read(fixture),Archive.read(output/'edited.pvf'),{path:expected})
    if result['changed_entries']!=1:
        raise ValueError('Unexpected changes in the exported archive')
    report=dict(sample=sample,original_archive=str(source),original_sha256=original_sha,
                product_jar_sha256=jar_hash,full_original_opened=fixture==source,fixture=str(fixture),
                original_body_sha256=digest(before),verified_export_body_sha256=digest(expected),
                container_verification=result,cases=observed)
    (output/'wdm-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(output/'wdm-verified.json',flush=True)


if __name__ == '__main__':
    p=argparse.ArgumentParser()
    p.add_argument('sample',choices=CASES)
    p.add_argument('output',type=Path)
    p.add_argument('--archive',type=Path,help='Original PVF from the documented seven-archive inventory')
    p.add_argument('--product',type=Path,default=ROOT/'pvf-product/build/product/PVFStudio-0.15.27')
    args=p.parse_args()
    dest=args.output.resolve()
    if not dest.is_relative_to(ROOT/'build') or dest.exists(): raise ValueError('Use a fresh output under build/')
    source=args.archive
    if source is None:
        cached=ROOT/'build/original-panels-round2'/args.sample/'source.json'
        if not cached.exists(): p.error('Pass --archive with the path to the original PVF')
        source=Path(json.loads(cached.read_text('utf8'))['original_archive'])
    execute(args.product.resolve(),dest,source.resolve(),args.sample)
