#!/usr/bin/env python3
"""Generuje konfiguracje EvenMoreFish (emf-config/) i mape konwersji LiteFish -> EMF
(src/main/resources/litefish-mapa.yml) z plikow LiteFish.

Uzycie (python3 -I, bez zaleznosci poza PyYAML):
  python3 -I tools/generuj_emf_config.py --litefish <plugins/LiteFish> --emf-domyslne <rozpakowany EvenMoreFish.jar> --repo .

Ryby wodne: jedna rzadkosc EMF na kategorie LiteFish (biomy jak w LiteFish),
waga LiteFish (kg) = "length" EMF, cena LiteFish (za kg) = worth-multiplier ryby.
Stare ryby LiteFish (old_data, id 1744*/1745*) trafiaja do rzadkosci "archiwalne",
ktorej nie da sie zlowic (requirements.disabled), ale mozna je sprzedac.
Lowienie w lawie robi PerfectFishing (EMF wylacza lawe na Folii), wiec lawa
idzie do config.yml PerfectFishing (sekcja lava-fishing.loot) - generowana tu jako
src/main/resources/lava-loot.yml do wklejenia/porownania.
"""
import argparse, json, os, re, shutil, sys, unicodedata
import yaml

PL = str.maketrans({'ą':'a','ć':'c','ę':'e','ł':'l','ń':'n','ó':'o','ś':'s','ź':'z','ż':'z',
                    'Ą':'A','Ć':'C','Ę':'E','Ł':'L','Ń':'N','Ó':'O','Ś':'S','Ź':'Z','Ż':'Z'})

# kolory za ciemne na tle opisu przedmiotu
JASNE = {'bagno': '#5FA04A', 'gleboka_ciemnosc': '#8A6CFF'}


def slug(s):
    s = s.translate(PL)
    s = unicodedata.normalize('NFKD', s).encode('ascii', 'ignore').decode()
    s = re.sub(r'[^A-Za-z0-9]+', '_', s).strip('_').lower()
    return s

def strip_codes(s):
    s = re.sub(r'§x(§[0-9A-Fa-f]){6}', '', s or '')
    s = re.sub(r'§.', '', s)
    s = re.sub(r'<[^>]*>|\{#[0-9A-Fa-f]{6}\}', '', s)
    return s.strip()

def hex_of(s):
    m = re.search(r'§x((?:§[0-9A-Fa-f]){6})', s or '')
    if m:
        return '#' + m.group(1).replace('§', '').upper()
    m = re.search(r'<#([0-9A-Fa-f]{6})>|\{#([0-9A-Fa-f]{6})\}', s or '')
    if m:
        return '#' + (m.group(1) or m.group(2)).upper()
    return None

LEGACY = {'§9': '#5555FF', '§c': '#FF5555', '§7': '#AAAAAA', '§6': '#FFAA00', '§f': '#FFFFFF'}

def color_of_icon(name):
    h = hex_of(name)
    if h:
        return h
    for k, v in LEGACY.items():
        if (name or '').startswith(k):
            return v
    return '#FFFFFF'

# id rzadkosci EMF dla plikow kategorii LiteFish
KAT = {
    'Temperate': 'umiarkowany', 'Snow': 'snieg', 'Swamp': 'bagno', 'Jungle': 'dzungla',
    'Desert': 'pustynia', 'Ocean': 'ocean', 'Mushroom': 'grzyby', 'Caves': 'jaskinie',
    'Deep Dark': 'gleboka_ciemnosc',
}

OVERWORLD_INNE = ['PALE_GARDEN', 'NETHER_WASTES', 'SOUL_SAND_VALLEY', 'CRIMSON_FOREST', 'WARPED_FOREST',
                  'BASALT_DELTAS', 'THE_END', 'SMALL_END_ISLANDS', 'END_MIDLANDS', 'END_HIGHLANDS',
                  'END_BARRENS', 'THE_VOID']

def dump(path, data, header=''):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8') as f:
        if header:
            f.write(header.rstrip() + '\n')
        yaml.safe_dump(data, f, allow_unicode=True, sort_keys=False, width=200)

def lore_override():
    return [
        '{rarity}',
        '<gray><st>                            ',
        '{length_lore}',
        '{fish_lore}',
        '<gray><st>                            ',
        '{fisherman_lore}',
    ]

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--litefish', required=True)
    ap.add_argument('--emf-domyslne', required=True)
    ap.add_argument('--repo', default='.')
    a = ap.parse_args()
    lf = a.litefish
    out = os.path.join(a.repo, 'emf-config')
    res = os.path.join(a.repo, 'src', 'main', 'resources')
    if os.path.isdir(out):
        shutil.rmtree(out)
    os.makedirs(out)

    mapa = {}          # litefish id -> {rarity, fish, name, exp, price}
    pokryte = set()
    for fn in sorted(os.listdir(os.path.join(lf, 'configs', 'categories', 'water'))):
        kat = fn[:-4]
        if kat not in KAT:
            continue
        d = yaml.safe_load(open(os.path.join(lf, 'configs', 'categories', 'water', fn), encoding='utf-8'))
        rid = KAT[kat]
        biomes = d.get('biomes') or []
        pokryte.update(biomes)
        icon = d.get('icon') or {}
        kolor = None
        fish = {}
        idx = 0
        for r in d.get('rarities') or []:
            for x in r.get('drop') or []:
                it = x.get('item') or {}
                name = strip_codes(it.get('display_name'))
                kolor = kolor or hex_of(it.get('display_name'))
                key = slug(name)
                while key in fish:
                    key += '_2'
                wmin, wmax = (x.get('weight') or '1-1').split('-')
                price = float(x.get('price') or 0)
                idx += 1
                fish[key] = {
                    'displayname': name,
                    'item': {'material': it.get('material', 'COD').lower()},
                    'weight': float(x.get('chance') or 1),
                    'size': {'minSize': float(wmin), 'maxSize': float(wmax)},
                    'worth-multiplier': price,
                    'sort-index': idx,
                    'lore': ['<white>Cena: <#FF945A>%s$ <gray>za 1 kg' % (('%.2f' % price).rstrip('0').rstrip('.'))],
                }
                mapa[str(x['id'])] = {'rarity': rid, 'fish': key, 'name': name, 'color': kolor or '#FFFFFF',
                                     'exp': float(x.get('exp') or 0), 'price': price}
        kolor = kolor or color_of_icon(icon.get('display_name'))
        rar = {
            'id': rid,
            'disabled': False,
            # kategoria = lowisko (w /katalog); "Pospolita" zostaje w opisie zlowionej ryby
            'displayname': '<%s>%s' % (JASNE.get(rid, kolor), strip_codes(icon.get('display_name'))),
            'format': '<%s>{name}' % kolor,
            'item': {'material': (icon.get('material') or 'COD').lower()},
            'weight': 100,
            'broadcast': {'enabled': False, 'only-rods': False, 'range': -1},
            'catch-type': 'CATCH',
            'worth-multiplier': 0.0,
            'lore-override': ['<#FFFFFF>Pospolita' if l == '{rarity}' else l for l in lore_override()],
            'requirements': {'biome': biomes},
            'fish': fish,
        }
        dump(os.path.join(out, 'rarities', rid + '.yml'), rar,
             '# Wygenerowane z LiteFish: configs/categories/water/%s.yml (%s)\n'
             '# Waga LiteFish (kg) = length EMF; cena za kg = worth-multiplier ryby.' % (kat, strip_codes(icon.get('display_name'))))

    # biomy bez kategorii LiteFish -> zwykle ryby vanilla (jak LiteFish vanilla_fishing: true)
    reszta = sorted(set(OVERWORLD_INNE) - pokryte)
    g = yaml.safe_load(open(os.path.join(lf, 'configs', 'group_drop', 'Fish.yml'), encoding='utf-8'))
    pf = {}
    for x in g.get('drop') or []:
        mat = x['item']['material']
        pf[slug(mat)] = {'item': {'raw-material': mat.lower()}, 'weight': float(x.get('chance') or 1)}
    dump(os.path.join(out, 'rarities', 'pozostale.yml'), {
        'id': 'pozostale', 'disabled': False, 'displayname': '<gray>Zwykła', 'format': '<white>{name}',
        'item': {'material': 'cod'}, 'weight': 100, 'journal': False,
        'broadcast': {'enabled': False, 'only-rods': False, 'range': -1},
        'catch-type': 'CATCH', 'requirements': {'biome': reszta}, 'fish': pf,
    }, '# Biomy, ktorych LiteFish nie mial w zadnej kategorii (tam bylo zwykle lowienie vanilla).\n'
       '# Zwykle przedmioty (raw-material), bez danych EMF - jak vanilla.')

    # archiwalne ryby ze starej konfiguracji LiteFish (old_data/dropData.json)
    old = os.path.join(lf, 'old_data ', 'dropData.json')
    if not os.path.exists(old):
        old = os.path.join(lf, 'old_data', 'dropData.json')
    arch = {}
    if os.path.exists(old):
        dd = json.load(open(old, encoding='utf-8'))
        for b in dd.get('biomesIds', []):
            for x in b.get('dropsItem', []):
                it = x.get('item') or {}
                if not it.get('material') or not it.get('display_name'):
                    continue
                name = strip_codes(it['display_name'])
                key = slug(name)
                kol = hex_of(it['display_name']) or '#FFFFFF'
                price = float(x.get('price') or 0)
                if key not in arch:
                    arch[key] = {'displayname': name, 'item': {'material': it['material'].lower()},
                                 'worth-multiplier': round(price, 2), 'journal': False, 'track-in-database': False,
                                 'lore': ['<white>Cena: <#FF945A>%s$ <gray>za 1 kg' % (('%.2f' % price).rstrip('0').rstrip('.'))],
                                 '_kolor': kol}
                mapa[str(x['id'])] = {'rarity': 'archiwalne', 'fish': key, 'name': name, 'color': kol,
                                     'exp': 0.0, 'price': price}
    for v in arch.values():
        kol = v.pop('_kolor')
        v['displayname'] = '<%s>%s' % (kol, v['displayname'])
    dump(os.path.join(out, 'rarities', 'archiwalne.yml'), {
        'id': 'archiwalne', 'disabled': False, 'displayname': '<#9E9E9E>Archiwalna', 'format': '{name}',
        'item': {'material': 'cod'}, 'weight': 1, 'journal': False,
        'broadcast': {'enabled': False, 'only-rods': False, 'range': -1},
        'catch-type': 'CATCH', 'worth-multiplier': 0.0, 'lore-override': lore_override(),
        'requirements': {'disabled': True},
        'fish': arch,
    }, '# Ryby ze starej konfiguracji LiteFish (id 1744*/1745*), ktore gracze jeszcze maja.\n'
       '# Nie da sie ich zlowic (requirements.disabled), ale konwersja je tworzy i mozna je sprzedac.')

    # lawa (robi PerfectFishing)
    lava = yaml.safe_load(open(os.path.join(lf, 'configs', 'categories', 'lava', 'Lava Fishing.yml'), encoding='utf-8'))
    loot = []
    for r in lava.get('rarities') or []:
        items = []
        for x in r.get('drop') or []:
            it = x.get('item') or {}
            items.append({'id': x['id'], 'material': it['material'], 'amount': str(it.get('amount', '1')),
                          'health': int(float(x.get('health') or 1)), 'exp': float(x.get('exp') or 0)})
        loot.append({'name': r['name'], 'chance': float(r['chance']), 'items': items})
    dump(os.path.join(a.repo, 'emf-config', '..', 'tools', 'lava-loot.wygenerowane.yml'), {'loot': loot},
         '# Lup z lowienia w lawie (LiteFish configs/categories/lava). Wklejone do config.yml PerfectFishing: lava-fishing.loot')

    # mapa konwersji
    dump(os.path.join(res, 'litefish-mapa.yml'), {'fish': mapa},
         '# Mapa id ryby LiteFish (PDC litefish:id) -> ryba EvenMoreFish. Wygenerowane przez tools/generuj_emf_config.py.\n'
         '# exp = punkty poziomu wedkarza za zlowienie (jak LiteFish), name/color = nazwa do topki wagi.')

    # config.yml EMF: domyslny z jara + nasze zmiany (z zachowaniem komentarzy)
    src = open(os.path.join(a.emf_domyslne, 'config.yml'), encoding='utf-8').read()
    zmiany = [
        (r'(\ndatabase:\n  enabled: )false', r'\1true'),
        (r'(\n  catch-percentage: )[0-9.]+', r'\g<1>0'),
        (r'(\n  vault:\n(?:    #[^\n]*\n)*    enabled: )\w+', r'\1true'),
        (r"(\n    display: )'\{amount\}'", r"\1'{amount}$'"),
    ]
    for pat, rep in zmiany:
        nsrc, n = re.subn(pat, rep, src, count=1)
        if n != 1:
            print('UWAGA: nie zmieniono w config.yml:', pat, file=sys.stderr)
        src = nsrc
    open(os.path.join(out, 'config.yml'), 'w', encoding='utf-8').write(src)

    # gui po polsku
    TR = [
        ('EvenMoreFish - Sell Fish (Confirm)', 'Sprzedaż ryb (potwierdź)'), ('EvenMoreFish - Sell Fish', 'Sprzedaż ryb'),
        ('EvenMoreFish - Fish Journal', 'Katalog ryb'), ('EvenMoreFish - Main Menu', 'Wędkarstwo'),
        ('EvenMoreFish - Apply Baits', 'Przynęty na wędkę'), ('EvenMoreFish - Baits', 'Przynęty'),
        ('<bold><gold>Confirm Sell All', '<bold><gold>Potwierdź sprzedaż wszystkiego'),
        ('<bold><gold>Confirm Sell', '<bold><gold>Potwierdź sprzedaż'),
        ('<bold><gold>Sell All', '<bold><gold>Sprzedaj wszystko'), ('<bold><gold>Sell', '<bold><gold>Sprzedaj'),
        ('<dark_gray>Fish Shop', '<dark_gray>Sklep rybny'), ('<dark_gray>Inventory', '<dark_gray>Ekwipunek'),
        ('Total Value »', 'Wartość »'),
        ('<gray>Click this button to sell all', '<gray>Kliknij, aby sprzedać wszystkie'),
        ('<gray>the fish inside the shop menu.', '<gray>ryby włożone do tego menu.'),
        ('<gray>the fish in your inventory.', '<gray>ryby z ekwipunku.'),
        ('<yellow>» (Left-click) sell the fish.', '<yellow>» (LPM) sprzedaj ryby.'),
        ('<gray>» (Right-click) cancel.', '<gray>» (PPM) anuluj.'),
        ('First Page', 'Pierwsza strona'), ('Last Page', 'Ostatnia strona'), ('Next Page', 'Następna strona'),
        ('Previous Page', 'Poprzednia strona'), ('<red>Exit', '<red>Wyjście'),
        ('<dark_gray>Undiscovered Fish', '<dark_gray>Nieodkryta ryba'), ('<dark_gray>Undiscovered Rarity', '<dark_gray>Nieodkryta kategoria'),
        ("'<white>Caught: {times-caught}x'", "'<white>Złowiono: {times-caught}x'"),
        ("'<white>Discovered by: {discoverer}'", "'<white>Odkrył: {discoverer}'"),
        ("'<white>Found: {discover-date}'", "'<white>Odkryto: {discover-date}'"),
        ("'<white>Largest Size: {largest-size}cm'", "'<white>Najcięższa: {largest-size}kg'"),
        ("'<white>Smallest Size: {smallest-size}cm'", "'<white>Najlżejsza: {smallest-size}kg'"),
        ("'<white>Server Caught: {server-caught}x'", "'<white>Na serwerze: {server-caught}x'"),
        ("'<white>Server Largest: {server-largest}cm'", "'<white>Rekord serwera: {server-largest}kg'"),
        ("'<white>Server Smallest: {server-smallest}cm'", "'<white>Najlżejsza na serwerze: {server-smallest}kg'"),
        ('<white>Catch this fish', '<white>Złów tę rybę,'), ('<white>to unlock it here.', '<white>aby ją tu odblokować.'),
        ('<white>Catch a fish from this', '<white>Złów rybę z tej kategorii,'), ('<white>rarity to unlock it here.', '<white>aby ją tu odblokować.'),
        ('<aqua>→ Click to view caught fish', '<aqua>→ Kliknij, aby zobaczyć ryby'),
        ('<yellow>Exit to the Menu', '<yellow>Powrót do menu'),
    ]
    for rel in ['gui/sell/normal.yml', 'gui/sell/confirm.yml', 'gui/journal/fish.yml', 'gui/journal/rarities.yml']:
        t = open(os.path.join(a.emf_domyslne, rel), encoding='utf-8').read()
        for x, y in TR:
            t = t.replace(x, y)
        os.makedirs(os.path.dirname(os.path.join(out, rel)), exist_ok=True)
        open(os.path.join(out, rel), 'w', encoding='utf-8').write(t)

    print('ryb w mapie:', len(mapa), 'rzadkosci:', len(os.listdir(os.path.join(out, 'rarities'))))

if __name__ == '__main__':
    main()
