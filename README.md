# RichPlanner

Lokalna aplikacja na Windows do kontrolowania, analizowania i symulowania własnych finansów. Opiera się na
rzeczywistym portfelu wczytanym z raportów XTB i pokazuje, jak mógłby urosnąć majątek przy różnych założeniach.

Wszystko dzieje się na Twoim komputerze. Nie ma kont, rejestracji ani chmury, a dane nigdy nie są wysyłane
w internet.

## Pobieranie i instalacja

1. Wejdź na stronę [najnowszego wydania](https://github.com/Werner87/RichPlanner/releases/latest) i pobierz plik
   `RichPlanner-Setup-….exe`.
2. Uruchom go i wybierz folder instalacji. Java ani nic dodatkowego nie jest potrzebne, wszystko jest w środku.
3. Wymagany jest 64-bitowy Windows 10 lub 11.

Instalator nie jest podpisany cyfrowo, więc Windows może pokazać ostrzeżenie SmartScreen o nieznanym wydawcy. Wybierz
„Więcej informacji”, a potem „Uruchom mimo to”.

## Co potrafi

- **Import raportów XTB** (plik `.xlsx` albo archiwum `.zip`) z podglądem przed zapisem. Ten sam raport nie wejdzie
  dwa razy, a nieznany typ operacji zatrzymuje import zamiast po cichu fałszować wyniki.
- **Portfolio i Dashboard:** wartość majątku, wpłacony kapitał, zysk przed podatkiem, gotówka i pozycje. Kafelki
  i wykresy możesz ukrywać i przestawiać, a wykresy mają widok kołowy, tabelę i wybór okresu.
- **Symulator:** prognoza z Twojego portfela lub z wpisanych kwot. Uwzględnia wpłaty, stopę zwrotu, inflację,
  koszty i podatek, a wynik pokazuje brutto, po podatku i realnie. Każde konto (np. IKE) ma własne ustawienia.
  Możesz dodać wydarzenia życiowe: jednorazową wpłatę lub wypłatę albo zmianę miesięcznej wpłaty od wybranego miesiąca.
- **Niezależność finansowa:** z miesięcznych wydatków i stopy wypłaty liczy kwotę docelową, postęp i przewidywaną
  datę jej osiągnięcia, w kilku wariantach (oszczędnym, standardowym i komfortowym).
- **Plan i rzeczywistość:** nakłada zapisany plan na prawdziwą historię wartości z Twoich importów i pokazuje, czy jesteś
  przed planem, czy za nim.
- **Budżet:** przychody i wydatki (miesięczne lub roczne), nadwyżka, stopa oszczędności i podział na kategorie.
  Do wydatków możesz doliczyć średnią z zapisanych zakupów codziennych, z wybranego okresu.
- **Wydatki codzienne:** import zakupów z pliku CSV (nazwa produktu, cena za sztukę, ilość, cena razem) z podglądem
  przed zapisem. Data i sklep są podpowiadane z nazwy pliku, a ten sam plik nie wejdzie dwa razy. Zakupy widać
  w podziale na miesiące i kategorie i można je usunąć.
- **Scenariusze:** zapisywanie, kopiowanie i porównywanie założeń, porównanie opcji dla wolnej gotówki oraz test
  na danych historycznych instrumentu, wczytywanych z pliku CSV albo pobieranych z internetu na Twoje polecenie.
- **Kopia zapasowa** w jednym pliku, przywracanie i czyszczenie danych. Usunąć można też pojedyncze konto razem
  z jego importami (przed usunięciem powstaje kopia awaryjna).
- Ciemny i jasny motyw, podpowiedzi przy trudniejszych pojęciach, płynne animacje i możliwość przestawiania modułów
  przeciąganiem z wciśniętym Ctrl.

Prognozy są zawsze oznaczone jako prognozy i nigdy nie mieszają się z danymi rzeczywistymi z raportów.

## Prywatność

- Dane (baza, obrazy) leżą w folderze `%APPDATA%\richplanner-desktop` na Twoim komputerze.
- Na co dzień aplikacja działa bez internetu. Połączenie włącza się wyłącznie na Twoje wyraźne polecenie i tylko na
  czas jednej operacji: pobrania cen historycznych (wysyłany jest sam symbol instrumentu) oraz sprawdzenia
  i pobrania aktualizacji. Przed każdą taką operacją aplikacja pyta o zgodę.
- Raporty XTB nie są nigdzie wysyłane ani przechowywane poza bazą aplikacji.

## Aktualizacje

W menu „Aktualizacje” aplikacja sprawdza, czy jest nowsza wersja, i po Twojej zgodzie pobiera ją, instaluje i
uruchamia się ponownie. Przed instalacją zapisuje kopię awaryjną danych w folderze `backups-auto`. Pierwszą wersję
z tą funkcją trzeba zainstalować ręcznie, kolejne aktualizują się z poziomu aplikacji.

Co zmieniło się w danej wersji, opisuje strona [wydań](https://github.com/Werner87/RichPlanner/releases). Ten plik
opisuje aplikację ogólnie i zmienia się tylko wtedy, gdy zmienia się to, co aplikacja potrafi.

## Zastrzeżenie

RichPlanner to narzędzie edukacyjne. Wyniki symulacji opierają się na założeniach, które sam wpisujesz, i nie są
poradą finansową, inwestycyjną ani podatkową. Aplikacja nie jest powiązana z XTB.

## Dla programistów

Aplikacja składa się z backendu w Javie 21 (domena, import XLSX, SQLite, lokalne API) i interfejsu w Electron,
React i TypeScript z wykresami ECharts.

```powershell
cd backend
mvn package
cd ..\desktop
npm install
npm run dev
```

Wymagane są JDK 21, Maven i Node.js. `npm run dev` uruchamia interfejs oraz backend z
`backend/target/richplanner-backend.jar`, więc najpierw trzeba wykonać `mvn package`.
