# Adds one string's translations to every language file, keeping each file's
# own layout (one "key": "value" pair per line, new ones at the end):
#
#   python3 tools/i18n/add.py "Glass Blur" '{"de": "Glasunschärfe", "es": "…", …}'
import json, sys, os
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'shared', 'src', 'commonMain', 'composeResources', 'files', 'i18n')
def add(key, by_lang):
    for f in sorted(os.listdir(D)):
        lang = f[:-5]
        p = os.path.join(D, f)
        text = open(p, encoding='utf-8').read()
        data = json.loads(text)
        if key in data: continue
        val = by_lang[lang]
        lines = text.rstrip('\n').split('\n')
        assert lines[-1] == '}', (f, lines[-1])
        if not lines[-2].endswith(','): lines[-2] += ','
        lines.insert(-1, json.dumps(key, ensure_ascii=False) + ': ' + json.dumps(val, ensure_ascii=False))
        out = '\n'.join(lines) + ('\n' if text.endswith('\n') else '')
        json.loads(out)
        open(p, 'w', encoding='utf-8').write(out)
if __name__ == '__main__':
    add(sys.argv[1], json.loads(sys.argv[2]))
