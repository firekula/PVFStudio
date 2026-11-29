"""Exercise original XML names and original per-line terminators in the shipping desktop."""
import argparse
import csv
import json
from hashlib import sha256
from pathlib import Path

from original_panel_suite import Case, run, write_tsv
from remaining_variant_cases import ROOT, archive_bytes, inventory, read_selected
from verify_pvf import Archive, verify


XML = 'character/swordman/dsanimation/settings.xml'
CONTROL = 'character/swordman/animation/settings.xml'
LOG = 'equipment/character/common/title/title_powerwar_test.log'
TEXT = 'stackable/stackablenumbersection.txt'
CASES = [
    Case('xml', XML, 0, 2, 'settings', 'projectsettings'),
    Case('xml', XML, 1, 2, 'workpath', 'projectpath'),
    Case('xml', XML, 7, 1, '@gridwidth', '@cellwidth'),
    Case('plain-text', LOG, 0, 1, 'LF', 'CRLF'),
    Case('plain-text', LOG, 1, 1, 'LF', 'CR'),
    Case('plain-text', LOG, 4, 1, '末行', 'LF'),
    Case('plain-text', TEXT, 0, 1, 'CRLF', 'LF'),
]


def expectations(content):
    xml = content[XML]
    substitutions = [(b'<settings>', b'<projectsettings>'),
                     (b'</settings>', b'</projectsettings>'),
                     (b'<workpath ', b'<projectpath '),
                     (b' gridwidth="20"', b' cellwidth="20"')]
    for old, new in substitutions:
        if xml.count(old) != 1:
            raise ValueError('Original XML field differs from its recorded shape')
        xml = xml.replace(old, new)
    lines = content[LOG].split(b'\n')
    if len(lines) != 5 or lines[1] != b'' or not lines[-1] or b'\r' in content[LOG]:
        raise ValueError('Original UTF-8 log differs from its four physical LF terminators')
    txt = content[TEXT]
    if txt.count(b'\n') != 1 or not txt.endswith(b'\r\n'):
        raise ValueError('Original ACT1 text differs from its final CRLF')
    return {XML: xml, LOG: lines[0]+b'\r\n\r'+b'\n'.join(lines[2:])+b'\n', TEXT: txt[:-2]+b'\n'}


def prepare(root, act1, chapter70):
    if root.exists() or not root.is_relative_to(ROOT/'build'):
        raise ValueError('Use a new evidence path under this worktree build/')
    sources = {'70S2': (chapter70, [XML, CONTROL, LOG]), 'ACT1': (act1, [TEXT])}
    baselines = inventory()
    content, provenance = {}, {}
    for key, (archive, paths) in sources.items():
        original = read_selected(archive, paths, baselines[key])
        content.update(original)
        provenance[key] = dict(archive=str(archive.resolve()), sha256=baselines[key],
                               entries={p: sha256(b).hexdigest() for p,b in original.items()})
    expectations(content)
    root.mkdir()
    (root/'original-entries.pvf').write_bytes(archive_bytes(content, True))
    (root/'source.json').write_text(json.dumps(provenance, ensure_ascii=False, indent=2), encoding='utf-8')


def exercise(root, product, attempt):
    if Path(attempt).name != attempt:
        raise ValueError('Use a single run directory name')
    working = Archive.read(root/'original-entries.pvf')
    content = {e.path: working.plaintext(e) for e in working.entries}
    provenance = json.loads((root/'source.json').read_text(encoding='utf-8'))
    expected_hashes = {p:h for row in provenance.values() for p,h in row['entries'].items()}
    if {p: sha256(b).hexdigest() for p,b in content.items()} != expected_hashes:
        raise ValueError('Working subset differs from its source inventory')
    changed = expectations(content)
    jar = product/'app/lib/pvf-studio.jar'
    product_hash = sha256(jar.read_bytes()).hexdigest()
    output = root/attempt
    output.mkdir()
    (output/'source.json').write_text(json.dumps({'archives':provenance},ensure_ascii=False,indent=2),encoding='utf-8')
    result = {}
    for sample, declaration in provenance.items():
        entries = {p:content[p] for p in declaration['entries']}
        fixture = output/(sample+'.pvf')
        fixture.write_bytes(archive_bytes(entries,sample=='70S2'))
        per_archive = [c for c in CASES if c.path in entries]
        result[sample] = exercise_archive(product, output/sample, fixture, per_archive,
                                          {p:b for p,b in changed.items() if p in entries})
    if sha256(jar.read_bytes()).hexdigest()!=product_hash or any(v['product_sha256']!=product_hash for v in result.values()):
        raise ValueError('Product changed during the two desktop runs')
    (output/'attachment-structure-verified.json').write_text(json.dumps(result,ensure_ascii=False,indent=2), encoding='utf-8')


def exercise_archive(product, target, fixture, rows, changed):
    def cases(_, output):
        write_tsv(rows, output)
        return 8

    def audit(source, results):
        original = Archive.read(source)
        result = verify(original, Archive.read(results/'edited.pvf'), changed)
        for filename, expected in [
            ('resource-design-history.tsv', [(c.panel,c.path,c.before,c.after) for c in rows]),
            ('resource-design-reopened.tsv', [(c.panel,c.path,c.before,c.after,c.after) for c in rows]),
        ]:
            with (results/filename).open(encoding='utf-8', newline='') as stream:
                if list(csv.reader(stream, delimiter='\t')) != [list(r) for r in expected]:
                    raise ValueError('Unexpected desktop observations: '+filename)
        result['product_sha256'] = sha256((product/'app/lib/pvf-studio.jar').read_bytes()).hexdigest()
        result['fields'] = [dict(panel=c.panel,path=c.path,row=c.row,col=c.col,before=c.before,after=c.after) for c in rows]
        result['payload_sha256'] = {p: sha256(b).hexdigest() for p,b in changed.items()}
        (results/'attachment-structure-verified.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')

    run(product/'app',target,'smoke',fixture,resource_design=True,resource_suite=(cases,audit))
    return json.loads((target/'smoke-results/attachment-structure-verified.json').read_text(encoding='utf-8'))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root',type=Path)
    action = parser.add_subparsers(dest='action', required=True)
    prep = action.add_parser('prepare')
    prep.add_argument('act1', type=Path)
    prep.add_argument('chapter70', type=Path)
    play = action.add_parser('exercise')
    play.add_argument('product', type=Path)
    play.add_argument('attempt')
    args = parser.parse_args()
    if args.action == 'prepare':
        prepare(args.root.resolve(), args.act1, args.chapter70)
    else:
        exercise(args.root.resolve(), args.product.resolve(), args.attempt)
