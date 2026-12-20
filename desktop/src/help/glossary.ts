/** Plain-language explanations of terms used in the app. Shown on hover or focus next to the term. */
export const GLOSSARY = {
  nominal: {
    title: 'Wartość nominalna',
    text: 'Kwota w złotych taka, jaka będzie na koncie, bez uwzględnienia inflacji. Za tę samą kwotę za kilka lat kupisz jednak mniej niż dziś.',
  },
  real: {
    title: 'Wartość realna (w dzisiejszych cenach)',
    text: 'Wartość nominalna podzielona przez skumulowaną inflację od daty startu symulacji. Pokazuje, ile dzisiejszych złotych kupiłoby się za tę kwotę w przyszłości. Inflacja jest tu odejmowana tylko raz.',
  },
  gross: {
    title: 'Brutto',
    text: 'Kwota przed odjęciem podatku.',
  },
  net: {
    title: 'Po podatku (netto)',
    text: 'Brutto minus podatek, który zapłaciłbyś, sprzedając wszystko w tym dniu. Podatek liczymy od zysku, czyli od wartości ponad podstawę kosztową.',
  },
  netReal: {
    title: 'Realnie po podatku',
    text: 'Kwota po podatku przeliczona na dzisiejsze ceny, czyli z uwzględnieniem inflacji. Najbliższa odpowiedzi na pytanie, ile naprawdę będziesz mieć do wydania.',
  },
  costBasis: {
    title: 'Podstawa kosztowa',
    text: 'Ile faktycznie zapłaciłeś za posiadane aktywa. Podatek liczy się od zysku ponad tę kwotę. Przy starcie z portfela przybliżam ją wpłaconym kapitałem, a rzeczywista podstawa to koszt zakupu poszczególnych pozycji.',
  },
  capital: {
    title: 'Wpłacony kapitał',
    text: 'Wpłaty z zewnątrz minus wypłaty. Kupno instrumentu nie jest wpłatą, bo pieniądze zostają w majątku. Przelewy między Twoimi kontami nie liczą się podwójnie.',
  },
  netWorth: {
    title: 'Wartość majątku',
    text: 'Pozycje (instrumenty) razem z gotówką, według wyceny z ostatniego raportu. Aplikacja nie pobiera cen z internetu, więc wycena jest z dnia raportu.',
  },
  profit: {
    title: 'Zysk brutto',
    text: 'Wartość majątku minus wpłacony kapitał, przed podatkiem. Zysk jeszcze niezrealizowany, dopóki nie sprzedasz pozycji.',
  },
  invested: {
    title: 'Zainwestowane netto',
    text: 'Suma zakupów minus sprzedaże instrumentów, po cenie zakupu. Pokazuje, ile pieniędzy jest w instrumentach, a ile leży jako gotówka.',
  },
  growth: {
    title: 'Przyrost',
    text: 'Wartość minus to, co wpłaciłeś. Czyli ile dołożył wzrost cen i procent, a nie Twoje wpłaty.',
  },
  valuationDate: {
    title: 'Wycena z dnia',
    text: 'Raport z XTB zawiera wartość pozycji tylko z dnia jego wygenerowania. Aplikacja nie zgaduje cen z innych dni, więc historia wycen rośnie z kolejnymi importami.',
  },
  annualReturn: {
    title: 'Stopa zwrotu',
    text: 'Oczekiwany roczny wzrost wartości, nominalny, w złotych i przed kosztami. Dla instrumentu w obcej walucie powinna obejmować też zmianę kursu do złotego. To założenie, a nie obietnica ani prognoza rynku.',
  },
  inflation: {
    title: 'Inflacja',
    text: 'Założony roczny wzrost cen w Polsce. Służy tylko do obliczenia wartości realnej i nie obniża stopy zwrotu drugi raz.',
  },
  fee: {
    title: 'Koszty roczne',
    text: 'Roczny koszt jako procent salda, np. opłata funduszu (TER), prowizje i spread. Pomniejsza wynik każdego miesiąca.',
  },
  indexation: {
    title: 'Roczny wzrost wpłat',
    text: 'O ile procent rocznie rośnie wpłata miesięczna, np. razem z pensją. 0 oznacza stałą kwotę.',
  },
  scenarios: {
    title: 'Scenariusze',
    text: 'Trzy stopy zwrotu: ostrożna, bazowa i optymistyczna. Pokazują rozrzut możliwych wyników, ale nie wyznaczają granic. Rzeczywisty wynik może być lepszy lub gorszy.',
  },
  goal: {
    title: 'Cel',
    text: 'Kwota, którą chcesz osiągnąć. Symulator pokazuje, w którym miesiącu wartość po raz pierwszy ją osiągnie, albo że nie stanie się to w wybranym horyzoncie.',
  },
  goalBasis: {
    title: 'Cel liczony na wartości',
    text: 'Na której z czterech wartości sprawdzamy cel: nominalnej lub realnej, brutto lub po podatku. Najostrożniejsza jest realna po podatku.',
  },
  withdrawalRate: {
    title: 'Stopa wypłaty',
    text: 'Jaką część portfela na koniec horyzontu wypłacasz rocznie jako dochód. To migawka jednego roku: nie sprawdza, czy portfel wystarczy na lata.',
  },
  oneOff: {
    title: 'Jednorazowa wypłata',
    text: 'Kwota pobrana z portfela na koniec horyzontu. Podatek liczymy proporcjonalnie do udziału zysku w portfelu, co jest przybliżeniem rzeczywistego rozliczenia pozycji.',
  },
  taxAssumption: {
    title: 'Założenie podatkowe',
    text: 'Stawka podatku od zysku przy wypłacie. 19% to podatek od zysków kapitałowych na zwykłym koncie, a IKE po spełnieniu warunków wypłaty bywa wolne od podatku. To założenie do edycji, nie porada podatkowa. Sprawdź aktualne przepisy.',
  },
  ike: {
    title: 'IKE',
    text: 'Indywidualne Konto Emerytalne. Przy wypłacie po spełnieniu ustawowych warunków zysk jest zwolniony z podatku. Obowiązuje roczny limit wpłat, którego symulator nie pilnuje.',
  },
  sensitivity: {
    title: 'Wpływ zmiany założeń',
    text: 'Jak zmieniłby się wynik, gdybyś zmienił jedno założenie, np. wpłacał o 10% więcej albo miał stopę zwrotu o punkt procentowy niższą. Pomaga zobaczyć, co ma największe znaczenie.',
  },
  forecast: {
    title: 'Prognoza',
    text: 'Wynik symulacji z założeń, które wpisujesz. To nie są dane rzeczywiste i nie zmienia ona niczego w Twoim portfelu.',
  },
  accountSplit: {
    title: 'Ustawienia per konto',
    text: 'Każde konto jest liczone osobno, z własną wpłatą, podatkiem i stopą, bo np. IKE i zwykłe konto różnią się podatkiem. Wynik łączny to suma kont.',
  },
  quoteCurrency: {
    title: 'Waluta notowania',
    text: 'Waluta, w której instrument jest notowany na giełdzie (np. USD). XTB sam przelicza złotówki przy zakupie. Wartości w aplikacji zostają w PLN, tak jak w raporcie.',
  },
  isin: {
    title: 'ISIN',
    text: 'Międzynarodowy 12-znakowy kod papieru wartościowego. Z jego początku wynika kraj rejestracji funduszu (np. IE to Irlandia). Raporty XTB go nie zawierają, więc wpisujesz go ręcznie.',
  },
  distribution: {
    title: 'Akumulacyjny albo dystrybucyjny',
    text: 'Fundusz akumulacyjny reinwestuje dywidendy i procent w siebie, więc jego cena rośnie szybciej. Dystrybucyjny wypłaca je Ci jako gotówkę.',
  },
  replication: {
    title: 'Replikacja',
    text: 'Fizyczna: fundusz kupuje papiery z indeksu. Syntetyczna: odwzorowuje indeks umową z bankiem (swap). Różnią się ryzykiem kontrahenta i kosztami.',
  },
  ter: {
    title: 'TER',
    text: 'Całkowity roczny koszt funduszu jako procent wartości, już wliczony w cenę jednostki. Dla ETF-ów zwykle od kilku setnych do ok. 0,5%.',
  },
  cashOptions: {
    title: 'Opcje dla wolnych środków',
    text: 'Każda opcja to osobna symulacja tej samej kwoty. Zwrot wpisujesz w złotych. Dla ETF-a w dolarach powinien obejmować też zmianę kursu USD/PLN.',
  },
  backtest: {
    title: 'Test na danych historycznych',
    text: 'Pokazuje, co by się stało, gdybyś w przeszłości regularnie kupował ten instrument, liczone na prawdziwych cenach. To dane z przeszłości, a nie prognoza. Przeszłe wyniki nie gwarantują przyszłych.',
  },
  adjustedPrice: {
    title: 'Cena skorygowana',
    text: 'Cena zamknięcia poprawiona o wypłacone dywidendy i podziały akcji, więc odpowiada zwrotowi całkowitemu. Dla funduszy akumulacyjnych jest bliska zwykłej cenie, dla dystrybucyjnych wyższa w przeszłości.',
  },
  cagr: {
    title: 'Średnioroczny zwrot (CAGR)',
    text: 'Stała roczna stopa, która przy procencie składanym dałaby ten sam wynik między dwiema datami. Zależy mocno od wybranego okresu, więc patrz na kilka okien czasu.',
  },
  annualizedReturn: {
    title: 'Stopa zwrotu z Twoich wpłat',
    text: 'Roczna stopa uwzględniająca daty i kwoty każdej wpłaty (XIRR). Odpowiada na pytanie, ile zarabiały pieniądze, które faktycznie wpłacałeś w kolejnych miesiącach. Liczona przed podatkiem.',
  },
  volatility: {
    title: 'Zmienność',
    text: 'Roczne odchylenie standardowe miesięcznych zwrotów. Im wyższa, tym mocniej cena waha się wokół trendu. Nie mówi, w którą stronę.',
  },
  drawdown: {
    title: 'Maksymalne obsunięcie',
    text: 'Największy spadek od szczytu do późniejszego dołka w historii. Pokazuje, jak głęboko bywało źle, zanim kurs się odbił.',
  },
  fxHistory: {
    title: 'Kurs waluty',
    text: 'Instrument notowany w dolarach lub euro przeliczamy na złote według kursu z danego dnia, więc wynik zawiera także zmiany kursu. Potrzebujesz historii kursu (np. USD/PLN).',
  },
  fiNumber: {
    title: 'Kwota niezależności finansowej',
    text: 'Kapitał, z którego możesz co roku wypłacać na wydatki bez wyczerpywania go, przy założonej stopie wypłaty. Liczymy ją jako roczne wydatki podzielone przez stopę wypłaty, powiększone o podatek od wypłat. Kwota jest w dzisiejszych cenach.',
  },
  safeWithdrawal: {
    title: 'Stopa bezpiecznej wypłaty',
    text: 'Jaki procent kapitału wypłacasz rocznie. Często przyjmuje się 3–4%, ale to reguła kciuka, a nie gwarancja. Niższa stopa daje większy zapas bezpieczeństwa i wyższą kwotę niezależności.',
  },
  coastFi: {
    title: 'Coast FI',
    text: 'Kapitał, który przy zadanych założeniach urośnie sam do kwoty niezależności w wybranym czasie, bez dalszych wpłat. Jeśli już go masz, możesz przestać dopłacać, a cel nadal będzie osiągnięty.',
  },
  gainShare: {
    title: 'Udział zysku w wypłacie',
    text: 'Podatek płacisz tylko od zysku, a nie od wpłaconego kapitału. To założenie mówi, jaka część każdej wypłaty jest zyskiem. Im dłużej inwestujesz, tym zwykle wyższa. Założenie do edycji, nie porada podatkowa.',
  },
  fiVariants: {
    title: 'Warianty wydatków',
    text: 'Ta sama kwota wydatków w trzech poziomach: oszczędny (mniej niż dziś), standardowy (tyle co dziś) i komfortowy (więcej). Pokazują, jak bardzo styl życia zmienia czas do niezależności.',
  planVsActual: {
    title: 'Plan kontra rzeczywistość',
    text: 'Plan startuje od rzeczywistej wartości z wybranej daty importu i rośnie według założeń, które podajesz. Porównujemy go z prawdziwymi wycenami z kolejnych importów. Między importami nic nie dorysowujemy.',
  },
  monthsAhead: {
    title: 'Przed planem / za planem',
    text: 'O ile miesięcy wcześniej lub później plan osiągnąłby wartość, którą naprawdę masz. Dodatni wynik to jesteś przed planem, ujemny to za planem.',
  },
  marketEffect: {
    title: 'Efekt rynku',
    text: 'Różnica między rzeczywistością a planem po odjęciu tego, że wpłacałeś więcej lub mniej niż zakładał plan. Pokazuje, ile różnicy wynika z wyników inwestycji, a ile z Twoich wpłat.',
  lifeEvents: {
    title: 'Wydarzenia życiowe',
    text: 'Rzeczy, które zmieniają plan w konkretnym miesiącu: jednorazowa wpłata (premia, spadek), jednorazowa wypłata (zakup), albo nowa wysokość miesięcznej wpłaty (podwyżka, przerwa). Przerwa to zmiana wpłaty na zero, a potem zmiana na dawną kwotę.',
  savingsRate: {
    title: 'Stopa oszczędności',
    text: 'Jaką część dochodu zostawiasz po wydatkach: nadwyżka podzielona przez dochód. Przy ujemnej wartości wydajesz więcej, niż zarabiasz. To jeden z głównych czynników czasu dojścia do niezależności finansowej.',
  },
  budgetSurplus: {
    title: 'Nadwyżka',
    text: 'Dochody minus wydatki w przeliczeniu na miesiąc. To kwota, którą realnie możesz odkładać lub inwestować, o ile budżet jest kompletny.',
  },
} as const;

export type TermKey = keyof typeof GLOSSARY;
