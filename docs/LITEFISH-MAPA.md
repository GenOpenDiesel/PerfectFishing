# LiteFish 5.10.17 → PerfectFishing 1.3.0 + EvenMoreFish 2.6.0

LiteFish jest płatny i zamknięty, a na Folii/CanvasMC nie działa. Na ekonomii łowienie przejmują:
**EvenMoreFish** (ryby, sprzedaż, katalog, konkursy) oraz **PerfectFishing** (minigra, lawa,
poziomy, statystyki, placeholdery `lfish`, konwersja). Nic z kodu LiteFish tu nie trafiło:
odwzorowujemy tylko zachowanie i konfigurację.

Stan danych na ekonomii (21.12): 10 622 profile graczy, z czego 681 coś złowiło (razem 88 372 ryby).
Poziomy: 0 → 10 485 graczy, 1 → 90, 2 → 23, 3 → 11, 4 → 8, 5 → 5.
Mniej więcej połowa połowów to łup z lawy.

| Funkcja LiteFish | Czym zastąpiona | Uwagi |
|---|---|---|
| Ryby w biomach (kategorie biomów, szanse, waga 1–6 kg, cena × waga, kolory hex) | EMF: `emf-config/rarities/*.yml` (generator `tools/generuj_emf_config.py`) | Każda kategoria biomów to rzadkość EMF z warunkiem `biome`. Waga = długość EMF (w komunikatach „kg”). Cena = `worth-multiplier` × waga. 129 ryb aktywnych. |
| Ryby historyczne (`old_data`) | EMF: `rarities/archiwalne.yml` z `requirements.disabled: true` | Nie da się ich złowić, służą tylko do konwersji starych itemów. |
| Biomy bez kategorii (vanilla_drop) | EMF: `rarities/pozostale.yml` (dorsz/łosoś/tropikalna/rozdymka) | |
| Minigra hookBar (10 kropek, znacznik odbija się, cel losowy, życia 🎣, postęp w podtytule) | PerfectFishing `minigame-mode: litefish`, sekcja `litefish.water` | Kolory z `dot_style.yml`. Liczba trafień: `target-score` (domyślnie 2–4). W LiteFish było to `health` ryby (1–5); EMF nie ma takiego pola. |
| Łowienie w lawie (spławik pływa, ryba z cząsteczek, łup 80/15/5) | PerfectFishing `lava-fishing` + `litefish.lava` | EMF na Folii wyłącza łowienie w lawie i w voidzie. Łup i szanse 1:1 z LiteFish. |
| Łowienie w voidzie | pominięte | W LiteFish szansa 0. |
| Poziomy wędkarza (Ranga D…SS, need_exp, exp za rybę) | PerfectFishing `levels`, exp w `litefish-mapa.yml` | Wiadomość o awansie jak w LiteFish. Nagrody: lista komend (w LiteFish puste). |
| Statystyki gracza (caught, failed, rekordy) | PerfectFishing `wedkarze.yml` | Import: `/pfish import-litefish` (idempotentny). |
| Topka max_weight / max_catch | PerfectFishing, tak jak w LiteFish: jeden wpis na gracza | `%lfish_max_weight_N_*%`, `%lfish_max_catch_N_*%`. |
| Placeholdery `%lfish_*%` (Topper `eko_statistic_fish_caught`, hologramy FancyHolograms) | PerfectFishing `LfishExpansion` (`placeholders-lfish: lfish`) | Hologramów i Toppera nie trzeba zmieniać. `treasures` = 0, `vanilla_mode` = off. |
| `/lfish sell`, `/lfish catalog` (automsg.sk, CommandWhitelist) | PerfectFishing `/lfish` (alias `/fish`) → `/emf shop`, `/emf journal` | Do whitelisty komend trzeba dodać `emf`. |
| Sklep ryb (GUI sprzedaży) | EMF `/emf shop`, `/emf sellall` (`gui/sell/*.yml` po polsku) | |
| Katalog ryb | EMF `/emf journal` (`gui/journal/*.yml`, wymaga bazy sqlite) | |
| Podsumowanie połowu nad spławikiem (TextDisplay) | PerfectFishing `catch-summary` | |
| Przełącznik „vanilla mode” | EMF `/emf toggle` (PerfectFishing go respektuje) | |
| Ryby u graczy (PDC `litefish:id`/`litefish:weight`) | PerfectFishing `LiteFishConverter` → ryby EMF | Konwersja przy wejściu (ekwipunek i enderchest), przy otwarciu kontenera (także GUI VariableEnderChests), przy podniesieniu, w shulkerach, oraz komendami. Wędkarz z linii „Angler:” w lore. |
| Turnieje | EMF konkursy (`competitions/` puste) | W LiteFish był tylko przykład, `activeTournaments` puste. |
| Przynęty | EMF baits (`baits/` puste, `catch-percentage: 0`) | U graczy nie znaleziono przynęt LiteFish. |
| Akwaria | **etap 2** | Katalog danych LiteFish pusty: nikt nie używał. |
| Pułapki na ryby | **etap 2** | Jak wyżej. |
| Łowiska (spots) | **etap 2** | Jak wyżej. Można odtworzyć regionami WorldGuard i warunkiem `region` w EMF. |
| Własne wędki (`fishing_rods.json`) | pominięte | Plik pusty. |
| Enchanty LiteFish (unbreaking, luck_of_the_sea → luckDrop) | częściowo | Unbreaking działa jak w vanilla (PerfectFishing zużywa wędkę). Luck of the Sea nie zwiększa rzadkości. Etap 2, jeśli będzie potrzebne. |
| Skarby (treasure) | pominięte | `treasure_caught` było 0 u wszystkich. W EMF zawsze dostaje się rybę. |

## Kolejność wdrożenia na ekonomii

1. Serwer wyłączony. `LiteFish-*.jar` → poza `plugins/`. Katalog `plugins/LiteFish/` zostaje, bo czyta z niego import.
2. Stary `plugins/EvenMoreFish/` (z lipca) → kopia zapasowa. Zawartość `emf-config/` → `plugins/EvenMoreFish/`. Jar EvenMoreFish 2.6.0.
3. `PerfectFishing-1.3.0-folia.jar` (albo wersja Paper). Stary config dostanie nowe sekcje automatycznie.
4. Po starcie: `/pfish import-litefish`. Ryby graczy konwertują się same. Na start dla obecnych można dać `/pfish konwertuj all-online`.
5. CommandWhitelist: dodać `emf`. Automsg zostaje (`/lfish sell` działa).
