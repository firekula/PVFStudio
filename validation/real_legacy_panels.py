"""Exercise four untouched CP949 DNF_Single resource bodies inside a small native Legacy container."""
import argparse
import hashlib
import json
import re
import struct
from pathlib import Path

from real_resource_panels import ROOT, Case, run, write_html_report
from verify_pvf import Archive, verify


SPECS = [
    (Case('character', 'character/swordman/swordman.chr', '@范围 X', 2, '40', '41', '角色定义'),
     r'^\[폭\][ \t]+(40)[ \t]+10\b'),
    (Case('monster', 'monster/goblin/bombkagel.mob', '@范围 X', 2, '40', '42'),
     r'^\[폭\][ \t]+(40)[ \t]+10\b'),
    (Case('tile', 'map/hendonmyre/tile/bar00.til', 0, 0, '2', '1'),
     r'^\[통과 속성\][ \t]*\r?\n[ \t]*(2)(?=[ \t])'),
    (Case('animation', 'character/swordman/animation/attack1.ani', 0, 3, '50', '55'),
     r'^\[FRAME000\][^\r\n]*\r?\n(?:(?!^\[FRAME\d+\]).)*?^\[DELAY\][ \t]+(50)(?=\s)'),
]
CONTROL = 'character/character.lst'


def digest(data):
    return hashlib.sha256(data).hexdigest()


def legacy_fixture(source, entries):
    """Retain original encrypted payloads, include only selected paths, rebuild native absolute offsets and links."""
    tree_size = (len(entries) + 1) * 1028
    header = bytearray(source.data[:32])
    struct.pack_into('<III', header, 8, tree_size, len(entries), len(entries))
    tree = bytearray(tree_size)
    blocks = bytearray()
    for i, entry in enumerate(entries):
        offset = len(header) + len(tree) + len(blocks)
        cipher = source.ciphertext(entry)
        link = offset + 24 + len(cipher) if i + 1 < len(entries) else offset
        slot = i * 1028
        tree[slot:slot+1024] = entry.raw_path
        struct.pack_into('<I', tree, slot+1024, offset)
        blocks.extend(struct.pack('<6I', 1, 1, offset, entry.length, entry.length, link))
        blocks.extend(cipher)
    return bytes(header + tree + blocks)


def prepare(path, root):
    source = Archive.read(path)
    if source.format != 'LEGACY':
        raise ValueError('Expected a native fixed-directory Legacy PVF')
    by_path = {e.path: e for e in source.entries}
    paths = [case.path for case, _ in SPECS] + [CONTROL]
    chosen = [by_path[p] for p in paths]
    bodies = {e.path: source.plaintext(e) for e in chosen}
    after = {}
    for case, pattern in SPECS:
        data = bodies[case.path]
        if data.decode('cp949').encode('cp949') != data:
            raise ValueError(f'{case.path}: source does not round-trip in CP949')
        matched = list(re.finditer(pattern.encode('cp949'), data, re.MULTILINE | re.DOTALL))
        if len(matched) != 1 or matched[0][1] != case.before.encode('ascii'):
            raise ValueError(f'{case.path}: native target is missing or ambiguous')
        start, end = matched[0].span(1)
        after[case.path] = data[:start] + case.after.encode('ascii') + data[end:]
    raw = legacy_fixture(source, chosen)
    root.mkdir(parents=True, exist_ok=True)
    fixture = root / 'legacy-original-bodies.pvf'
    if fixture.exists():
        if fixture.read_bytes() != raw:
            raise ValueError(f'Existing fixture differs: {fixture}')
    else:
        with fixture.open('xb') as output:
            output.write(raw)
    reopened = Archive.read(fixture)
    if reopened.format != 'LEGACY' or [e.path for e in reopened.entries] != paths:
        raise ValueError('Wrong fixture container or records')
    for entry in reopened.entries:
        if reopened.plaintext(entry) != bodies[entry.path] or reopened.ciphertext(entry) != source.ciphertext(by_path[entry.path]):
            raise ValueError(f'Fixture did not preserve original payload: {entry.path}')
    verify(reopened, reopened, {})
    metadata = dict(container='LEGACY', encoding='MS949 / CP949', original_archive=str(path),
                    original_sha256=digest(source.data), fixture_sha256=digest(raw),
                    fixture_size=len(raw), body_bytes=sum(map(len,bodies.values())),
                    original_body_sha256={p:digest(b) for p,b in bodies.items()})
    (root/'fixture-metadata.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2), encoding='utf-8')
    return fixture, metadata, after


def cases(_, target):
    with target.open('x', encoding='utf-8', newline='\n') as out:
        for case, _ in SPECS:
            fields = [case.panel, case.path, case.row, case.col, case.before, case.after]
            if case.view:
                fields.append(case.view)
            print(*fields, sep='\t', file=out)
    return 8


def check_results(source, results, metadata, after):
    checked = verify(Archive.read(source), Archive.read(results/'edited.pvf'), after)
    observed = (results/'resource-design-reopened.tsv').read_text(encoding='utf-8').splitlines()
    history = (results/'resource-design-history.tsv').read_text(encoding='utf-8').splitlines()
    if len(observed) != len(SPECS) or len(history) != len(SPECS):
        raise ValueError('Unexpected desktop result count')
    rows = []
    for i, (case, _) in enumerate(SPECS):
        if observed[i].split('\t') != [case.panel, case.path, case.before, case.after, case.after]:
            raise ValueError(f'Reopen failed: {case.path}')
        if history[i].split('\t') != [case.panel, case.path, case.before, case.after]:
            raise ValueError(f'Undo/redo failed: {case.path}')
        png = f'reopened-panels/{i+1:02d}-{case.panel}.png'
        if not (results/png).is_file():
            raise ValueError(f'Missing screenshot: {png}')
        rows.append(dict(panel=case.panel,path=case.path,before=case.before,undo_observed=case.before,
                         redo_observed=case.after,undo_redo_exercised=True,draft=case.after,
                         reopened=case.after,screenshot=png))
    report = dict(metadata,container_verification=checked,cases=rows)
    (results/'resource-design-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2), encoding='utf-8')
    write_html_report(results,report)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--archive', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--product', type=Path)
    args = parser.parse_args()
    root = args.output.resolve()
    if not root.is_relative_to(ROOT/'build'):
        parser.error('Use this worktree’s build directory for validation output')
    fixture, metadata, after = prepare(args.archive.resolve(), root)
    print(fixture, metadata['fixture_size'], metadata['fixture_sha256'], flush=True)
    if args.product:
        run(args.product.resolve()/'app', root, 'smoke', fixture, resource_design=True,
            resource_suite=(cases,lambda path, results:check_results(path,results,metadata,after)))


if __name__ == '__main__':
    main()
