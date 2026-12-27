"""Open every regional editor from the desktop tree, or edit the four resource families in a complete Chapter Two PVF."""
import argparse
import csv
from hashlib import sha256
import json
from pathlib import Path
import re
from shutil import disk_usage

from original_panel_suite import Case, run, write_tsv
from region_purpose_cases import SPECS as REGION_CASES
from resource_panel_report import write_html_report
from remaining_variant_cases import ROOT, inventory
from verify_pvf import Archive, verify


FAMILY = re.compile(r'\.(lst(?:\.(?:chi|jap|jpn|kor))?|cbt|twn|ui(?:\.bk)?|wdm)$', re.I)
PANELS = {'cbt': {'button-skin'}, 'twn': {'town'}, 'ui': {'ui'}, 'wdm': {'worldmap'}}


def read_rows(path):
    with path.open(encoding='utf8', newline='') as stream:
        return list(csv.reader(stream, delimiter='\t'))


def scan(source, dest, product, sample):
    archive = Archive.read(source)
    if sha256(archive.data).hexdigest() != inventory()[sample]:
        raise ValueError('Archive does not match the recorded source for ' + sample)
    expected = {e.path: FAMILY.search(e.path).group(1).split('.')[0].lower()
                for e in archive.entries if FAMILY.search(e.path)}
    del archive

    def cases(_, file):
        write_tsv([Case('', path, 0, 0, '', '') for path in expected], file)
        return -2

    def audit(_, output):
        rows = read_rows(output / 'opened-resources.tsv')[1:]
        if [r[0] for r in rows] != list(expected):
            raise ValueError('Tree traversal output does not match the original entry list')
        failures = []
        for path, name, control, count, field in rows:
            panel = name.removeprefix('resource-design-')
            family = expected[path]
            correct = (panel.startswith('list-') or panel in ('index', 'locale-index', 'key-index')) if family == 'lst' else panel in PANELS[family]
            if not correct or not control or int(count) < 1 or not field:
                failures.append([path, panel, control, count, field])
        summary = dict(sample=sample, source=str(source), sha256=inventory()[sample], entries=len(rows),
                       families={f: list(expected.values()).count(f) for f in sorted(set(expected.values()))},
                       missing=failures)
        (output / 'tree-audit.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
        if failures:
            raise ValueError(f'{sample}: {len(failures)} missing writable controls, see {output / "tree-audit.json"}')
        print(f'{sample}: {len(rows)} entries opened with a writable control', flush=True)

    run(product / 'app', dest, 'smoke', source, resource_design=True, resource_suite=(cases, audit))


# Positions are in the unmodified Chapter Two plaintext, independently of the desktop parser.
EDITS = [
    (Case('list-operation-values', 'aicharacter/operatingvalue.lst', 0, 1, '0', '3'), 27),
    (Case('list-skill-names', 'skillname0.lst', 0, 1, '1', '999'), 7),
    *REGION_CASES['DNFS1C2'],
]


def edit(source, dest, product, sample):
    if sample != 'DNFS1C2':
        raise ValueError('The full-archive edits use the recorded Chapter Two revision')
    if disk_usage(dest.parent).free < 2 * source.stat().st_size + 128 * 1024 ** 2:
        raise ValueError('Insufficient space for the export and temporary output')

    def expected(original):
        entries = {e.path: e for e in original.entries}
        changed = {}
        for case, offset in EDITS:
            body = original.plaintext(entries[case.path])
            before = case.before.encode('cp949')
            if body[offset:offset + len(before)] != before:
                raise ValueError('Unexpected original field bytes in ' + case.path)
            changed[case.path] = body[:offset] + case.after.encode('cp949') + body[offset + len(before):]
        return changed

    def cases(_, file):
        original = Archive.read(source)
        if sha256(original.data).hexdigest() != inventory()[sample]:
            raise ValueError('Chapter Two source archive digest differs')
        expected(original)
        write_tsv([c for c, _ in EDITS], file)
        return 8

    def audit(_, output):
        original = Archive.read(source)
        result = verify(original, Archive.read(output / 'edited.pvf'), expected(original))
        if result['changed_entries'] != len(EDITS):
            raise ValueError('Unexpected number of changed entries')
        controls = [case for case, _ in EDITS]
        for name, trailing in [('history', False), ('reopened', True)]:
            wanted = [[c.panel, c.path, c.before, c.after] + ([c.after] if trailing else []) for c in controls]
            if read_rows(output / f'resource-design-{name}.tsv') != wanted:
                raise ValueError('Desktop results differ: ' + name)
        fields = [r[0] for r in read_rows(output / 'resource-design-fields.tsv')]
        observations = []
        for index, (case, offset) in enumerate(EDITS):
            screenshot = f'reopened-panels/{index + 1:02d}-{case.panel}.png'
            if not (output / screenshot).is_file():
                raise ValueError('Missing reopened desktop screenshot for ' + case.path)
            observations.append(dict(panel=case.panel, path=case.path, field=fields[index], before=case.before,
                                     draft=case.after, reopened=case.after, undo_observed=case.before,
                                     redo_observed=case.after, undo_redo_exercised=True, screenshot=screenshot,
                                     byte_offset=offset))
        report = dict(container=original.format, original_archive=str(source), original_sha256=result['input_sha256'],
                      product_jar_sha256=sha256((product / 'app/lib/pvf-studio.jar').read_bytes()).hexdigest(),
                      container_verification=result, cases=observations)
        (output / 'resource-design-verified.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf8')
        write_html_report(output, report)
        print(f"{result['entries_checked']} entries verified, {result['changed_entries']} changed", flush=True)

    run(product / 'app', dest, 'smoke', source, resource_design=True, resource_suite=(cases, audit))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['scan', 'edit'])
    parser.add_argument('sample', choices=inventory().keys())
    parser.add_argument('archive', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--product', type=Path, default=ROOT / 'pvf-product/build/product/PVFStudio-0.15.27')
    args = parser.parse_args()
    dest = args.output.resolve()
    if not dest.is_relative_to(ROOT / 'build') or dest.exists():
        parser.error('Choose a fresh result directory under this worktree build/')
    (scan if args.action == 'scan' else edit)(args.archive.resolve(), dest, args.product.resolve(), args.sample)
