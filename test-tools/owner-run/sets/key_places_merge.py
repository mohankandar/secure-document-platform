"""Design chat 13 Dec 10:47 item 2: add the generator's labels and places to an answer key that already exists.

A rebuilt set (same generator, same seed) carries `places` per document; the key in use may differ from the rebuild in
which list a value is on (kinds_off.py moves switched-off kinds to must_not) or by hand corrections. So places are
carried over by content, never by list position: per document and page, a key entry takes the place of the rebuild's
entry with the same characters (letters and digits), the n-th same value taking the n-th place in the rebuild's order.
A key entry with no match gets no place (never guessed). Every other field of the key stays exactly as it was.

Usage: python key_places_merge.py KEY REBUILT_INDEX [--write]
Prints counts and file names only, never values. Exit 1 when the two do not hold the same documents.
"""
import json
import re
import sys


def norm(s):
    return re.sub(r'[^0-9A-Za-z]', '', str(s)).upper()


def rebuilt_places(doc):
    """{(page, characters): [place, ...]} in the rebuild's order (expected first, then must_not, as the key lists)."""
    out = {}
    lists = {'expected': doc.get('expected', []), 'must_not': doc.get('must_not', [])}
    for name in ('expected', 'must_not'):
        by_index = {p['i']: p for p in doc.get('places', []) if p['list'] == name}
        for i, e in enumerate(lists[name]):
            p = by_index.get(i)
            out.setdefault((e[2], norm(e[1])), []).append(p)
    return out


def merge_doc(key_doc, new_doc):
    """The key document's places from the rebuilt document. Returns (places, placed, entries)."""
    pool = rebuilt_places(new_doc)
    taken = {}
    places, entries = [], 0
    for name in ('expected', 'must_not'):
        for i, e in enumerate(key_doc.get(name, [])):
            entries += 1
            k = (e[2], norm(e[1]))
            n = taken.get(k, 0)
            taken[k] = n + 1
            cands = pool.get(k, [])
            p = cands[n] if n < len(cands) else None
            if p:
                places.append(dict(list=name, i=i, label=p.get('label'), value_box=p['value_box'], label_box=p.get('label_box')))
    return places, len(places), entries


def merge(key, rebuilt):
    nd = {d['file']: d for d in rebuilt['documents']}
    missing = [d['file'] for d in key['documents'] if d['file'] not in nd]
    placed = entries = 0
    for d in key['documents']:
        if d['file'] in nd:
            d['places'], p, n = merge_doc(d, nd[d['file']])
            placed += p
            entries += n
    return missing, placed, entries


def main():
    key_path, new_path = sys.argv[1], sys.argv[2]
    key = json.load(open(key_path, encoding='utf-8'))
    rebuilt = json.load(open(new_path, encoding='utf-8'))
    missing, placed, entries = merge(key, rebuilt)
    print(f'{key_path}: {len(key["documents"])} documents, {placed} of {entries} values placed, '
          f'{sum(1 for d in key["documents"] for p in d.get("places", []) if p["label"])} with a label')
    for f in missing[:10]:
        print('NOT IN THE REBUILD', f)
    if missing:
        sys.exit(1)
    if '--write' in sys.argv:
        key.setdefault('changes', []).append('2026-12-13: places (labels and boxes) from the generator (design chat 13 Dec 10:47)')
        json.dump(key, open(key_path, 'w', encoding='utf-8'), indent=1, ensure_ascii=False)
        print('written')


if __name__ == '__main__':
    main()
