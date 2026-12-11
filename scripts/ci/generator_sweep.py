"""Select and summarize the nightly generator compile sweeps (GeneratorsTest, external profile).

`matrix` lists the generators VersionTrackCatalog marks SUPPORTED and those of them in REPORT_ONLY. `report` reads one raw sweep log and writes
the phase results, a deduplicated javac error list and, after a failure, a copy of the kept workspace's sources
and element definitions without Gradle caches or build outputs. The sweep's pass/fail status comes from its
nightly.py receipt; `report` fails by itself only when a passed receipt never built the generated workspace.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import shutil

CATALOG = Path(__file__).resolve().parents[2] / 'src/main/java/dev/copperbench/tracks/VersionTrackCatalog.java'
# These generators' sweeps still run and report, but a failure does not fail the nightly while their templates do
# not compile. Delete a generator from this set to make its sweep fail the nightly.
REPORT_ONLY = frozenset({'fabric-26.2', 'neoforge-26.2', 'neoforge-1.20.1'})
LOADER_STATUS = re.compile(r'new LoaderStatus\(\s*LoaderId\.\w+,\s*"([^"]+)",[^;]*?\bSupportStatus\.(\w+),')
BUILD_PHASE = 'Testing workspace build with mod elements'
ANSI = re.compile(r'\x1b\[[0-9;]*m')
PHASE = re.compile(r'^GeneratorsTest > .*> (?P<phase>[^>]+?) (?P<status>PASSED|FAILED|SKIPPED)\s*$')
KEPT = re.compile(r'\] Kept workspace (?P<path>\S.*?)\s*$')
DIAGNOSTIC = re.compile(r'^\s*(?P<file>\S.*?\.java):(?P<line>\d+): (?:error|错误): (?P<message>.*?)\s*$')
# A blank line, javac's error count, Gradle's own output or the next log4j record ends an excerpt.
DIAGNOSTIC_END = re.compile(r'^\s*$|^\s*\d+ (?:errors?|warnings?|个错误|个警告)\s*$'
                            r'|^\s*(?:> Task |> Compilation failed|FAILURE:|BUILD |\* What went wrong|\* Try:'
                            r'|\w+Test > |\d{4}-\d{2}-\d{2}-\d{2}:\d{2}:\d{2} \[)')
MAX_CONTINUATION_LINES = 8
SUMMARY_ERRORS = 20
WORKSPACE_EXCLUDED_DIRECTORIES = {'.gradle', '.idea', '.vscode', 'build', 'out', 'bin', 'run', 'runs', 'logs'}
MAX_COPIED_FILE_BYTES = 8 * 1024 * 1024


def supported_generators(catalog: Path = CATALOG):
    """Return the exact generators the product catalog marks SUPPORTED, in catalog order."""
    source = catalog.read_text(encoding='utf-8')
    rows = LOADER_STATUS.findall(source)
    if len(rows) != source.count('new LoaderStatus('):
        raise ValueError(f'{catalog.name}: cannot read every LoaderStatus; update LOADER_STATUS in {Path(__file__).name}')
    generators = tuple(generator for generator, status in rows if status == 'SUPPORTED')
    if not generators or len(set(generators)) != len(generators):
        raise ValueError(f'{catalog.name}: no supported generator or a duplicate one: {generators}')
    return generators


def matrix():
    generators = supported_generators()
    value = json.dumps(generators)
    report_only = json.dumps([generator for generator in generators if generator in REPORT_ONLY])
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
            stream.write(f'generators={value}\nreport_only={report_only}\n')
    print(value)
    print(f'report-only: {report_only}')


def parse_phases(lines):
    """Return each reported phase once, in order, keeping its last reported status."""
    phases = {}
    for line in lines:
        match = PHASE.search(line)
        if match:
            phases[match['phase'].strip()] = match['status'].lower()
    return [{'phase': phase, 'status': status} for phase, status in phases.items()]


def parse_javac_errors(lines):
    """Return distinct javac errors with their source excerpt; Gradle 9 prints each one twice."""
    errors, seen, current = [], set(), None
    for line in lines:
        match = DIAGNOSTIC.match(line)
        if match:
            key = (match['file'].replace('\\', '/'), int(match['line']), match['message'])
            current = None
            if key not in seen:
                seen.add(key)
                current = {'file': key[0], 'line': key[1], 'message': key[2], 'excerpt': [line.strip()]}
                errors.append(current)
            continue
        if current is None:
            continue
        if DIAGNOSTIC_END.search(line) or len(current['excerpt']) > MAX_CONTINUATION_LINES:
            current = None
        else:
            current['excerpt'].append(line.rstrip())
    return errors


def kept_workspace(lines):
    paths = [match['path'] for match in map(KEPT.search, lines) if match]
    return paths[-1] if paths else None


def copy_workspace(source: Path, destination: Path):
    """Copy sources, element definitions and build scripts; skip caches, outputs and large binaries."""
    copied = skipped = 0
    for root, directories, files in os.walk(source):
        directories[:] = sorted(name for name in directories if name not in WORKSPACE_EXCLUDED_DIRECTORIES)
        for name in sorted(files):
            path = Path(root) / name
            if path.is_symlink() or path.stat().st_size > MAX_COPIED_FILE_BYTES:
                skipped += 1
                continue
            target = destination / path.relative_to(source)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, target)
            copied += 1
    return copied, skipped


def receipt_failed(results: Path):
    try:
        receipt = json.loads((results / 'sweep.json').read_text(encoding='utf-8'))
        return receipt.get('status') != 'passed'
    except (OSError, ValueError, AttributeError):
        return True


def markdown(generator, phases, errors, workspace, workspace_note, sweep_failed, unproven):
    status = 'failed' if sweep_failed else 'passed'
    lines = [f'### Generator compile sweep: {generator} ({status})', '']
    if phases:
        lines += ['| Phase | Result |', '| --- | --- |']
        lines += [f"| {row['phase'].replace('|', '/')} | {row['status']} |" for row in phases]
    elif not unproven:
        lines.append('No phase results were reported; the Copperbench build or test start failed. See sweep.log.')
    if unproven:
        lines += ['', 'Gradle passed, but no generated workspace was built. Does GeneratorsTest know this generator id?']
    lines += ['', f'javac errors: {len(errors)} distinct in {len({error["file"] for error in errors})} files.']
    if errors:
        lines += ['', '```']
        for error in errors[:SUMMARY_ERRORS]:
            lines.append(f"{Path(error['file']).name}:{error['line']}: {error['message']}")
        if len(errors) > SUMMARY_ERRORS:
            lines.append(f'... {len(errors) - SUMMARY_ERRORS} more in javac-errors.txt')
        lines.append('```')
    lines += ['', f'Kept workspace: {workspace or "not reported"}{workspace_note}', '']
    return '\n'.join(lines)


def report(generator: str, results: Path, workspace_copy: Path | None):
    log = results / 'sweep.log'
    raw = log.read_text(encoding='utf-8', errors='replace') if log.is_file() else ''
    lines = ANSI.sub('', raw).splitlines()
    phases = parse_phases(lines)
    errors = parse_javac_errors(lines)
    workspace = kept_workspace(lines)
    # GeneratorsTest skips a generator id it does not know, and Gradle then passes without testing anything.
    built = any(row['phase'].endswith(BUILD_PHASE) and row['status'] == 'passed' for row in phases)
    unproven = not receipt_failed(results) and not built
    sweep_failed = receipt_failed(results) or unproven or any(row['status'] == 'failed' for row in phases)
    workspace_note = ''
    results.mkdir(parents=True, exist_ok=True)
    if sweep_failed and workspace_copy is not None:
        if workspace and Path(workspace).is_dir():
            copied, skipped = copy_workspace(Path(workspace), workspace_copy)
            workspace_note = f' (copied {copied} files to {workspace_copy.as_posix()}, skipped {skipped})'
        else:
            workspace_note = ' (not found on this runner, nothing copied)'
    with (results / 'javac-errors.txt').open('w', encoding='utf-8') as stream:
        stream.write(f'{len(errors)} distinct javac errors reported by the {generator} sweep\n\n')
        for error in errors:
            stream.write('\n'.join(error['excerpt']) + '\n\n')
    summary = {'schemaVersion': 1, 'generator': generator, 'sweepFailed': sweep_failed,
               'passedWithoutBuild': unproven, 'phases': phases, 'javacErrors': len(errors),
               'javacErrorFiles': len({error['file'] for error in errors}),
               'keptWorkspace': workspace}
    (results / 'sweep-summary.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n',
                                                encoding='utf-8')
    text = markdown(generator, phases, errors, workspace, workspace_note, sweep_failed, unproven)
    if os.environ.get('GITHUB_STEP_SUMMARY'):
        with open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8') as stream:
            stream.write(text + '\n')
    print(text)
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    actions = parser.add_subparsers(dest='action', required=True)
    actions.add_parser('matrix', help='Print the supported generators as JSON and set the generators and '
                                      'report_only job outputs')
    summarize = actions.add_parser('report', help='Write phase results and javac errors next to the sweep receipt')
    summarize.add_argument('--generator', required=True)
    summarize.add_argument('--results', type=Path, required=True,
                           help='nightly.py output directory holding sweep.log and sweep.json')
    summarize.add_argument('--workspace-copy', type=Path,
                           help='Copy the kept workspace here when the sweep failed')
    args = parser.parse_args()
    if args.action == 'matrix':
        matrix()
        return 0
    return 1 if report(args.generator, args.results, args.workspace_copy)['passedWithoutBuild'] else 0


if __name__ == '__main__':
    raise SystemExit(main())
