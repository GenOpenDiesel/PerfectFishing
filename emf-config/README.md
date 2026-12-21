# Konfiguracja EvenMoreFish 2.6.0 „jak LiteFish”

Zawartość tego katalogu kopiuje się do `plugins/EvenMoreFish/` (przy wyłączonym serwerze).
Pliki wygenerował `tools/generuj_emf_config.py` z konfiguracji LiteFish 5.10.17 (ryby, biomy,
szanse, zakresy wagi, ceny, hex-kolory) — ręczne zmiany najlepiej robić w generatorze.

- `rarities/*.yml` — jedna rzadkość na kategorię biomów LiteFish (umiarkowany, śnieg, bagno, …);
  ryba = ryba LiteFish (nazwa PL, kolor, waga = szansa, rozmiar = waga w kg, cena = `worth-multiplier` za 1 kg),
- `rarities/pozostale.yml` — biomy bez kategorii w LiteFish (vanilla: dorsz/łosoś/tropikalna/rozdymka),
- `rarities/archiwalne.yml` — stare ryby LiteFish (`old_data`), wyłączone z łowienia; tylko do konwersji,
- `messages.yml`, `gui/` — po polsku, długość = waga w kg,
- `baits/`, `competitions/` — celowo puste (LiteFish nie miał używanych przynęt/turniejów);
  pusty folder blokuje rozpakowanie domyślnych.

Generowanie:

    python3 -I tools/generuj_emf_config.py --litefish <plugins/LiteFish> --emf-domyslne <rozpakowany jar EMF> --repo .
