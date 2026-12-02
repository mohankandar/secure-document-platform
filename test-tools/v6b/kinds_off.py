"""Task 0170: an expected file for kinds the entity has turned off.

python kinds_off.py INDEX_JSON KIND [KIND ...]     (KIND: EIN, ITIN, PASSPORT_NUMBER)

Run after v6bgen.py and before check_v6.py --annotate. Each value of a kind that is off moves from `expected` (to cover)
to `must_not` (must stay readable), under its label plus " (kind off)". `hard_for_ocr` keeps only values still to cover.
The kinds are written into `settings.kinds_off`, so owner-run switches them off and stops if one stays on.
Prints counts only, never values.
"""
import json, sys

LABELS = {
    'EIN': ['EIN'],
    'ITIN': ['ITIN'],
    'PASSPORT_NUMBER': ['Passport number', 'Passport number (MRZ line)'],
}


def turn_off(idx, kinds):
    unknown = [k for k in kinds if k not in LABELS]
    if unknown:
        raise SystemExit(f'no labels known for {", ".join(unknown)}')
    off = {label for k in kinds for label in LABELS[k]}
    moved = 0
    for d in idx['documents']:
        keep = [e for e in d['expected'] if e[0] not in off]
        gone = [e for e in d['expected'] if e[0] in off]
        d['expected'] = keep
        d['must_not'] = d['must_not'] + [[f'{e[0]} (kind off)', *e[1:]] for e in gone]
        if 'hard_for_ocr' in d:
            still = {e[1] for e in keep}
            d['hard_for_ocr'] = [v for v in d['hard_for_ocr'] if v in still]
        moved += len(gone)
    settings = idx.setdefault('settings', {})
    settings['kinds_off'] = sorted(set(settings.get('kinds_off', [])) | set(kinds))
    return moved


if __name__ == '__main__':
    path, kinds = sys.argv[1], sys.argv[2:]
    idx = json.load(open(path, encoding='utf-8'))
    moved = turn_off(idx, kinds)
    json.dump(idx, open(path, 'w', encoding='utf-8'), indent=1)
    print(f'moved {moved} values to must-not; kinds off: {", ".join(idx["settings"]["kinds_off"])}')
