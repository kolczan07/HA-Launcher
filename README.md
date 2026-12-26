# HA Launcher

Launcher na telefon z Androidem (10+) z panelem Home Assistant.

- **Pulpit:** siatka 4×6, do 9 stron, foldery, widżety Androida i kafelki Home Assistant obok ikon
- **Przytrzymanie i przeciągnięcie:** układanie; aplikacja na aplikacji tworzy folder
- **Przytrzymanie bez ruchu:** menu elementu, a na pustym miejscu menu pulpitu
- **Przesunięcie w górę:** aplikacje z grupami i wyszukiwarką telefonu i domu
- **Przesunięcie w dół:** powiadomienia (gesty można zmienić w ustawieniach)
- **Pokoje:** obszary z Home Assistant otwierane jak folder
- **Czat:** rozmowa z asystentem Home Assistant (Assist) na pulpicie
- **Muzyka:** ekran i odtwarzacz na pulpit dla Music Assistant (przez integrację w Home Assistant)
- **Ekran blokady:** własny ekran z pogodą, muzyką i podglądem domu oraz żywa tapeta według pory dnia i pogody
- **Wykresy:** historia czujnika z 24 godzin lub 7 dni
- **Wygląd:** styl Pixel z kolorami tapety, własne tapety, motywy, kolor akcentu i paczki ikon

Na HyperOS własne gesty nawigacji włącza się w ustawieniach launchera. Ukrycie przycisków systemowych wymaga
jednorazowo: `adb shell pm grant pl.mdinstal.launcher android.permission.WRITE_SECURE_SETTINGS`

Połączenie z Home Assistant działa tylko przy widocznym launcherze, żeby nie zużywać baterii.

## Budowanie

GitHub Actions buduje APK po każdym pushu na `main`. Do stałego podpisu potrzebne są sekrety
`KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` i `KEY_PASSWORD`. Tag `v*` tworzy wydanie.

Kod połączenia i aktualizacji pochodzi z MD-HomeAssistant.

Ikony interfejsu: Material Design Icons (Pictogrammers), Apache 2.0.
