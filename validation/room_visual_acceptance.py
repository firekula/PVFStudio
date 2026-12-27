"""Run the Chapter Two desktop room/reference regression and independently verify its two scene edits."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess

from verify_pvf import Archive, verify

ROOT = Path(__file__).resolve().parents[1]
C2 = 'd2157c2009be15987f645e858de47add79736a28c7a99c9b6c5e356f9e520cd6'


def verify_output(source, output):
    original = Archive.read(source)
    if hashlib.sha256(original.data).hexdigest() != C2:
        raise ValueError('This verification uses the recorded Chapter Two originals')
    entries = {entry.path: entry for entry in original.entries}
    before_after = {
        'ui/test/testbutton.ui': (b'0\t\t// x', b'37\t\t// x'),
        'town/hendonmyre.twn': (b'`HendonMyre/Hendon.map`', b'`HendonMyre/Hendon_Auction.map`'),
    }
    expected = {}
    for path, (before, after) in before_after.items():
        body = original.plaintext(entries[path])
        if before not in body:
            raise ValueError('Original field missing from ' + path)
        expected[path] = body.replace(before, after, 1)
    result = verify(original, Archive.read(output / 'edited.pvf'), expected)
    if result['changed_entries'] != 2:
        raise ValueError('Unexpected changed entry count')
    for name in ('verified.txt', 'grakkarak-room.png', 'tauarmy-incoming.png', 'hendon-overview.png',
                 'edited-ui.png', 'edited-town.png', 'reopened-ui.png', 'reopened-town.png'):
        if not (output / name).is_file():
            raise ValueError('Missing desktop evidence ' + name)
    (output / 'writeback-verified.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    print('Verified', len(entries), 'entries and both reopened scene changes')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path)
    parser.add_argument('npk', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--verify-existing', action='store_true')
    parser.add_argument('--product', type=Path, default=ROOT / 'pvf-product/build/product/PVFStudio-0.15.27')
    args = parser.parse_args()
    dest = args.output.resolve()
    if not dest.is_relative_to(ROOT / 'build'):
        raise ValueError('Save verification outputs under build/')
    if not args.verify_existing:
        if dest.exists():
            raise FileExistsError(dest)
        if shutil.disk_usage(ROOT).free < args.archive.stat().st_size * 3 + 512 * 1024 * 1024:
            raise ValueError('Insufficient space for export and verification')
        (dest / 'config').mkdir(parents=True)
        app = args.product.resolve() / 'app'
        jar = app / 'lib/pvf-studio.jar'
        command = [
            app / 'jbr/bin/java.exe', '@' + str(app / 'bin/pvf-studio.vmoptions'),
            '-Xbootclasspath/a:' + str(app / 'lib/nio-fs.jar'), '-Dpvf.studio.home=' + str(app),
            '-Didea.is.integration.test=true', '-Dpvf.smoke.roomReferences=true',
            '-Dpvf.smoke.roomWriteback=true', '-Dpvf.preview.npk=' + str(args.npk.resolve()),
        ]
        command.extend(f'-Didea.{key}.path={dest / key}' for key in ('config', 'system', 'log', 'plugins'))
        command.extend([
            '-cp', str(app / 'lib/platform-loader.jar') + ';' + str(jar),
            'studio.pvf.product.PvfStudioMain', '--smoke', args.archive.resolve(), dest / 'results',
        ])
        (dest / 'build-sha256.txt').write_text(hashlib.sha256(jar.read_bytes()).hexdigest(), encoding='ascii')
        with (dest / 'run.log').open('w', encoding='utf-8') as log:
            subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=600)
    verify_output(args.archive, dest / 'results')


if __name__ == '__main__':
    main()
