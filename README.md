# HA Launcher

Launcher na telefon z Androidem (10+) z panelem Home Assistant.

- **Pulpit:** zegar, do 20 ikon i dok na 5 aplikacji; działa bez sieci
- **Przesunięcie w górę:** wszystkie aplikacje z wyszukiwarką
- **Przesunięcie w lewo:** panel domu (światła, przełączniki, CWU, ogrzewanie, muzyka, domofon i wejścia)
- **Przytrzymanie:** ikony otwiera jej menu, pustego miejsca otwiera menu pulpitu

Połączenie z Home Assistant działa tylko przy widocznym launcherze, żeby nie zużywać baterii.

## Budowanie

GitHub Actions buduje APK po każdym pushu na `main`. Do stałego podpisu potrzebne są sekrety
`KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` i `KEY_PASSWORD`. Tag `v*` tworzy wydanie.

Kod połączenia i aktualizacji pochodzi z MD-HomeAssistant.
