#!/usr/bin/env python3
"""Run inside the v2.0 Android source directory. Report raw TAV status distributions."""
import collections
import importlib.util
import pathlib
import sys

path = pathlib.Path(__file__).resolve().with_name('verify-tav.py')
if not path.is_file():
    sys.exit('Put audit-tav-status.py beside v2.0 verify-tav.py and run again.')
spec = importlib.util.spec_from_file_location('tav_verify', path)
v = importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)
original = v.probe

def probe(*args, **kwargs):
    rows = original(*args, **kwargs)
    if rows is None:
        return None
    stats = collections.defaultdict(collections.Counter)
    for r in rows:
        remark = r.get('remark')
        if isinstance(remark, dict):
            value = repr(remark['remarkEn']) if 'remarkEn' in remark else '<missing remarkEn>'
        else:
            value = '<missing/null remark>' if remark is None else '<non-object remark>'
        c = stats[value]
        c['total'] += 1
        actual = r.get('atad')
        parsed = v.parse_date(actual)
        stad, etad = v.parse_date(r.get('stad')), v.parse_date(r.get('etad'))
        c['actual present'] += int(actual is not None and str(actual).strip() != '')
        c['actual valid'] += int(parsed is not None)
        c['actual future'] += int(parsed is not None and parsed > v.dt.datetime.now(v.TZ))
        c['actual invalid'] += int(actual is not None and str(actual).strip() != '' and parsed is None)
        c['estimate later'] += int(stad is not None and etad is not None and etad > stad)
        c['estimate earlier'] += int(stad is not None and etad is not None and etad < stad)
        if actual is not None and str(actual).strip() and parsed is None:
            c['invalid example: '+repr(actual)[:80]] += 1
    print('  Raw remarkEn distribution:')
    for name,c in sorted(stats.items()):
        print(f'    {name}: n={c["total"]}; atad present={c["actual present"]}; valid={c["actual valid"]}; future={c["actual future"]}; invalid={c["actual invalid"]}; etad later={c["estimate later"]}; earlier={c["estimate earlier"]}')
        for k,n in c.items():
            if k.startswith('invalid example:'): print('      '+k+f' ({n})')
    return rows
v.probe = probe
if __name__ == '__main__':
    sys.exit(v.main())
