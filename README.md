# RichPlanner – Financial Freedom Simulator

Lokalna aplikacja desktopowa (Windows) do symulowania przyszłego majątku na podstawie rzeczywistego
portfela z raportów XTB. Działa offline, bez kont i kluczy API. Jedyny wyjątek to pobieranie cen
historycznych na wyraźne polecenie użytkownika (przez bramkę sieci w backendzie, tylko na czas pobrania).
Okno aplikacji samo nigdy nie łączy się z internetem.

## Architektura

```
desktop/   Electron + React + TypeScript + ECharts   (warstwa wizualna)
backend/   Java 21, Maven                            (domena, import XLSX, SQLite, API)
```

Backend jest procesem potomnym Electrona. Nasłuchuje wyłącznie na `127.0.0.1` na losowym porcie,
a każde żądanie wymaga tokenu sesji generowanego przy starcie. Zamyka się, gdy zamknie się Electron.

Pakiety backendu (`pl.richplanner`): `api` (HTTP), `domain` (silnik symulacji, podatki; bez zależności od
UI i bazy), a w kolejnych etapach `app` (serwisy) i `infra` (SQLite, Apache POI).

## Zasady obliczeń (zaimplementowane)

- Pieniądze to `BigDecimal`. Zaokrąglanie: kwoty do 2 miejsc `HALF_UP`, wartości pośrednie do 15 miejsc.
  Zaokrągla się dopiero przy raportowaniu (`Rounding`).
- Stopy roczne są efektywne. Miesięczny czynnik to `(1+r)^(1/12)`, liczony przez `StrictMath`,
  więc wynik jest deterministyczny.
- Kolejność w miesiącu: wpłata → wzrost → koszt (`opłata/12`). Inflacja służy tylko do wartości realnej
  (dzielenie przez deflator), więc nie jest odejmowana dwa razy.
- Wartości brutto i netto (po podatku) są zawsze osobnymi polami. Podatek to jawny model
  (`TaxModel`), liczony od zysku względem bazy kosztowej.

## Uruchomienie (etapy 1–2)

Backend (testy i jar):

```powershell
cd backend
mvn test
mvn package
```

Desktop (wymaga Node.js; Java 21 w `PATH` albo zmienna `RICHPLANNER_JAVA`):

```powershell
cd desktop
npm install
npm run dev
```

`npm run dev` uruchamia Vite i Electron, który startuje `backend/target/richplanner-backend.jar`,
więc najpierw wykonaj `mvn package`.

## Plan etapów

1. Szkielet projektu ✔
2. Silnik symulacji, podatki, testy ✔
3. Baza SQLite, migracje, repozytoria ✔ (schemat V1 w `backend/src/main/resources/db/migration`)
4. Parser XLSX i ZIP raportów XTB, klasyfikacja operacji ✔ (`infra/xlsx`, `domain/report`)
5. Import: podgląd, deduplikacja, transakcja, blokada nieznanych typów ✔ (`app/ImportService`; endpointy HTTP i ekran importu w etapie 7)
6. Słownik instrumentów i walut (ISIN, waluta, karta instrumentu) ✔ (`app/InstrumentCatalogService`, migracja V2)
7. Portfolio (UI) ✔ (API HTTP na Jackson, `PortfolioService`, ekrany Portfolio i Import, karta instrumentu)
8. Dashboard (konfigurowalne kafelki) ✔ (widżety, wykresy ECharts, tabela jako alternatywa, układ w tabeli app_setting)
9. Symulator (UI) ✔
10. Scenariusze (w tym inwestowanie wolnej gotówki) ✔
10a. Dane historyczne i test na historii (Yahoo Finance na żądanie lub plik CSV, migracja V3, bramka sieci) ✔
11. Kopia zapasowa, przywracanie i instalator ✔ (kod gotowy; sam instalator nie był jeszcze zbudowany, patrz niżej)

## Kopia zapasowa

Ekran „Kopia zapasowa”: jeden plik `.zip` z bazą (VACUUM INTO, spójny także przy działającej aplikacji) i obrazami
instrumentów. Przywracanie sprawdza plik (format, bezpieczne nazwy wpisów, `integrity_check`, wersję schematu),
rozpakowuje go do `restore-pending`, a podmiana następuje przy starcie backendu. Poprzednie dane trafiają wtedy do
`backups-auto` w katalogu danych (`%APPDATA%\richplanner-desktop`).

## Instalator (Windows)

Wymaga JDK 21 z `jmods` (np. Temurin 21) w `JAVA_HOME` i zbudowanego jara backendu:

```powershell
cd backend; mvn package
cd ..\desktop; npm install; npm run dist
```

`npm run dist` buduje UI, własne okrojone środowisko Javy (`scripts/build-jre.ps1`, jlink, ok. 50 MB w
`build/jre`) i instalator NSIS w `desktop/release`. Dzięki temu na komputerze odbiorcy nie trzeba instalować Javy.
Instalator nie jest podpisany cyfrowo, więc Windows SmartScreen pokaże ostrzeżenie „nieznany wydawca”
(Więcej informacji, Uruchom mimo to). Dane użytkownika zostają po odinstalowaniu aplikacji.

## Wydania i aktualizacje

Aplikacja aktualizuje się z wydań (Releases) repozytorium GitHub. Na co dzień działa offline. Przed każdym
sprawdzeniem i pobraniem pyta o zgodę na połączenie z internetem (jak przy danych historycznych) i łączy się tylko z
github.com, a po zakończeniu zamyka połączenie. Nie wysyła przy tym żadnych danych z aplikacji. Pobrana aktualizacja
instaluje się sama: backend zapisuje najpierw kopię awaryjną danych w `backups-auto` (`before-update-*.zip`, zostaje
pięć ostatnich), potem aplikacja się zamyka i uruchamia ponownie. Bez kopii awaryjnej instalacja się nie rozpoczyna.

Wydanie nowej wersji:

1. Podnieś wersję w `desktop/package.json` oraz w `backend/pom.xml` i `LocalApiServer.VERSION` (musi być wyższa od
   poprzedniej, inaczej aplikacje nie zobaczą aktualizacji).
2. Zbuduj: `cd backend; mvn package`, potem `cd ..\desktop; npm run dist`. Powstają instalator, `.blockmap` i
   `latest.yml` w `desktop/release`.
3. Opublikuj: `npm run release` (pyta o potwierdzenie; wymaga `gh auth login`).

Uwagi:

- Repozytorium musi być publiczne, żeby aplikacja mogła pobierać wydania bez tokenu.
- Kto może opublikować wydanie w repozytorium, może zmienić program na komputerach z aplikacją. Zabezpiecz konto
  GitHub uwierzytelnianiem dwuskładnikowym.
- Instalator nie jest podpisany, więc Windows SmartScreen może ostrzegać przy pierwszej instalacji.
- Aktualizacja działa tylko w zainstalowanej aplikacji (nie w `npm run dev`). Pierwszą wersję z aktualizacjami
  trzeba zainstalować ręcznie, kolejne instalują się z poziomu aplikacji.
