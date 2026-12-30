# PerfectFishing

PerfectFishing adds a timing minigame to vanilla/EvenMoreFish fishing.

When a fish bites, players see a moving title/subtitle bar. They must reel in while the marker is inside the green zone. A perfect hit lets the catch continue; a miss cancels the catch.

## Tryb LiteFish (1.3.0)

Od 1.3.0 domyślny tryb to `minigame-mode: litefish` — łowienie działa jak w LiteFish 5.10.17
(który nie działa na Folii/CanvasMC), a ryby daje EvenMoreFish:

- minigra jak hookBar LiteFish: linia 10 kropek w tytule, znacznik odbija się od brzegów,
  trzeba kilka razy zaciąć na czerwonej kropce; pudło zabiera życie (🎣), postęp w podtytule,
- minigra rusza sama przy braniu (`litefish.start-on-bite: true`, od 1.3.1), w wodzie i w lawie,
- łowienie w lawie (EvenMoreFish na Folii go nie ma): spławik pływa, „ryba” z cząsteczek podpływa,
  łup 80/15/5 jak w LiteFish (`lava-fishing` w config.yml),
- poziomy wędkarza (Ranga D … SS), exp za ryby jak w LiteFish (`levels`, `litefish-mapa.yml`),
- podsumowanie połowu nad spławikiem, statystyki w `wedkarze.yml`,
- placeholdery zgodne z LiteFish `%lfish_...%` (Topper, hologramy bez zmian),
- `/lfish` i `/fish`: `sell`, `sellall`, `catalog`, `top`, `poziom` (przekierowanie do `/emf`),
- konwersja ryb LiteFish w ekwipunkach na ryby EMF i import statystyk/poziomów.

Konfiguracja EvenMoreFish 2.6.0 odwzorowująca ryby LiteFish leży w `emf-config/`
(wgrywa się ją do `plugins/EvenMoreFish/`). Mapa funkcji: `docs/LITEFISH-MAPA.md`.
`minigame-mode: classic` przywraca stary pasek PerfectFishing (opis niżej).

Jary: `PerfectFishing-<wersja>.jar` (Paper) i `PerfectFishing-<wersja>-folia.jar` (Folia/CanvasMC).

## Commands

- `/perfectfishing reload`
- `/pfish reload`
- `/pfish konwertuj <gracz|all-online>` — ryby LiteFish → EMF (wynik w logu i `konwersja.log`)
- `/pfish konwertuj-blok <świat> <x> <y> <z>` — pojemnik na mapie (skrzynie i tak konwertują się przy otwarciu)
- `/pfish import-litefish [katalog]` — statystyki i poziomy z `plugins/LiteFish/data/players`
  (można powtarzać, nie dubluje)
- `/lfish sell|sellall|catalog|top|poziom` (alias `/fish`)

## PlaceholderAPI

- `%perfectfishing_successes%`
- `%perfectfishing_fails%`
- `%perfectfishing_attempts%`
- `%perfectfishing_streak%`
- `%perfectfishing_best_streak%`
- `%perfectfishing_success_rate%`
- `%perfectfishing_flags%` — how many times the player has been flagged as suspicious
- `%perfectfishing_suspicious%` — `true`/`false`, whether the player is currently flagged
- `%perfectfishing_exploit_attempts%` — how many times the player tried to exploit the fishing minigame
- `%perfectfishing_level%`, `%perfectfishing_level_name%`, `%perfectfishing_level_exp%`, `%perfectfishing_level_need%`, `%perfectfishing_caught%`, `%perfectfishing_max_weight%`
- `%lfish_caught%`, `%lfish_failed%`, `%lfish_level%`, `%lfish_level_name%`, `%lfish_level_exp%`, `%lfish_level_need%`, `%lfish_max_weight%`, `%lfish_max_weight_<N>_name|fishname|weight%`, `%lfish_max_catch_<N>_name|amount%` — zgodne z LiteFish (`placeholders-lfish` w config.yml)
- `%perfectfishing_etf_toggle%` — `true`/`false`, whether the player has EvenMoreFish custom fishing toggled on (i.e. the minigame runs for them); empty for offline players. `%perfectfishing_emf_toggle%` is an alias.

## EvenMoreFish toggle

If EvenMoreFish is installed, the minigame only runs for players who have EMF custom fishing toggled **on**. A player who used `/emf toggle` to turn custom fishing off fishes the plain vanilla way with no timing bar. When EvenMoreFish is not installed the minigame runs for everyone as usual. This needs no configuration and no EMF dependency — the toggle is read straight from the player's persistent data.

## Anti-macro detection

The minigame requires reeling exactly when the marker is inside the green zone (random position, narrow window). A screen-reading macro gives itself away by having **both** a near-100% hit rate **and** a very low reaction-time variance at the same time — a human cannot do both. The plugin analyses a rolling window of recent attempts and flags a player once these signals overlap.

On a flag: a log entry, an alert to players holding `perfectfishing.alerts`, and optional console commands. Everything is configurable under the `anticheat` section in `config.yml`.

## Exploit logging

Separately from macro detection, the plugin logs players who try to abuse the (now patched) minigame bugs, so you can see who keeps trying:

- `SPAM_CATCH` — spamming clicks after missing the minigame (the "click 3× before the bobber resurfaces" trick).
- `INSTANT_REEL` — reeling before the bar is even shown, to skip the timing challenge.

Detected attempts are written to `plugins/PerfectFishing/exploity.log`, announced to holders of `perfectfishing.alerts`, and counted in `%perfectfishing_exploit_attempts%`. Configurable under the `exploit-logging` section in `config.yml`.

## Release Automation

Every push to `main` that changes code, resources, `pom.xml`, or the release workflow builds the plugin and creates a GitHub release with the compiled JAR (`auto-N`, Latest) and a second release `auto-N-folia` with the Folia jar (`scripts/folia-jar.sh`, not Latest).
