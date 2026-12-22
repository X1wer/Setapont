# Sétappont

[English version](README.en.md)

Lépésszámláló Androidra, **gyengénlátóknak és nagyszülőknek tervezve**: nagy betűk, erős kontraszt, kevés gomb,
TalkBack-címkék. A lépésekért pont jár, a pontokkal új szinteket lehet nyitni a
[Mahjong Nagyi](https://github.com/X1wer/Mahjong-Nagyi) és a [NagyAnyaCsavar](https://github.com/X1wer/NagyAnyaCsavar)
játékban. Eredetileg egy nagymamának készült, hogy a séta és a játék egymást segítse.

A név szójáték: **séta + app + pont**. (A technikai azonosítók – a csomagnév `hu.ulpifex.setapont`, a repó és az
APK fájlneve – az első változat óta változatlanok, hogy a frissítés és a játékok kapcsolata megmaradjon.)

> **Letöltés:** az aláírt APK a [kiadások oldalán](https://github.com/X1wer/Setapont/releases/latest) érhető el
> (`Setapont-<verzió>.apk`). A [RepoShelf](https://github.com/X1wer/reposhelf) alkalmazás katalógusába is felkerül.
> A GitHub Actions csak tesztel és **debug APK-t** készít; a kiadás aláírása a repón kívül történik.

## Funkciók

- **Ma:** a mai lépések nagy számmal, vastag csík a napi célig (alapból 3000 lépés, állítható), becsült távolság.
- **Pontok:** minden **1000 lépés 1 pont**, a napi cél elérése **+2 pont**. Az egyenleg és az előzmények
  („Lépésekért +3”, „Napi cél elérve +2”, „Mahjong Nagyi: 41–50. szint −1”) az appban látszanak.
- **A játékokban:** **1 pont = 10 új szint** a Mahjong Nagyiban vagy a NagyAnyaCsavarban. A játékok naponta 2 új
  szintet pont nélkül is adnak (Sétappont nélkül csak ennyit). A pont csak a játékos jóváhagyásával fogy.
- **Grafikon:** az utolsó 7 vagy 30 nap oszlopdiagramja a napi céllal; összesen, átlag, legjobb nap; napi lista.
- **Elért célok és sorozat:** hány napja egymás után éred el a célt, leghosszabb sorozat, 16 elérhető cél (első cél,
  3/7/14/30 nap egymás után, 10/50/100 elért nap, 5000 és 10 000 lépés egy nap alatt, összesen 10 ezertől 1 millió
  lépésig).
- **Értesítés** a napi cél elérésekor („Ügyes vagy! Elérted a mai célodat. +2 pont jutalom.”), kikapcsolható.
- **Állandó értesítés a mai lépésekkel:** összecsukva is nagy számmal („1 150 / 3 000 lépés”) és csíkkal; a szám színe
  a teljesítéssel pirosból narancson át zöldbe vált (világos és sötét értesítési sávon is jól olvasható árnyalatban).
- **Ajándékpont:** a Beállításokban kézzel adható pont (például ha valaki egy ideig nem tud sétálni).
- Három betűméret, világos és sötét (fekete-sárga) színek. Magyar és angol felület (a telefon nyelvét követi;
  Android 13-tól az alkalmazás nyelve külön is beállítható).
- Teljesen offline: **nincs internet-engedély**, reklám, analitika vagy fiók. A lépések és a pontok csak a telefonon
  vannak, biztonsági mentésbe sem kerülnek.

## Hogyan számol?

- **Lépésérzékelővel** (`Sensor.TYPE_STEP_COUNTER`): a telefon érzékelője maga számolja a lépéseket, az app
  csak időnként kiolvassa az összesítést. Ez a legpontosabb és a legtakarékosabb út; a legtöbb telefonban van ilyen.
- Mivel Android 9-től a háttérben futó app semmilyen érzékelőadatot nem kap, a Sétappont egy **csendes, állandó
  értesítéssel járó előtérszolgáltatást** futtat („health” típus). Ez szinte nem fogyaszt: az érzékelő akár 5 percig
  gyűjti a lépéseket, és 15 percenként (pontatlan riasztással) kéri el őket, közben a processzor alhat. Így jön időben
  a célértesítés, és a lépések a saját napjukra kerülnek.
- **Újraindítás:** a számláló a telefon újraindításakor nulláról indul; ezt a Sétappont felismeri (`BOOT_COUNT`, az
  eltelt idő, illetve a számláló csökkenése), és kikapcsolás előtt még egyszer kiolvassa a számlálót.
- **Napváltás:** az érzékelő minden lépéscsomagot időbélyeggel ad át, így a késve érkező, éjfél előtti lépések is az
  előző napra kerülnek.
- **Buszon, autóban:** a jármű döccenéseit a telefon lépésnek veheti. A Sétappont ezért csak a szabályos, sétáló
  ritmusú lépéseket számolja: a lépésérzékelő minden lépés idejét is megadja, és ha 8 egymást követő lépés közti idők
  nem hasonlóak (a busz döccenései véletlenszerűek), azokat nem számolja. A szimulációkban a lassú, egyenetlen járás
  is teljesen átment, a véletlenszerű döccenések nagy része kiesett. Kikapcsolható a Beállításokban („Buszon, autóban”).
- **Ha nincs lépésérzékelő:** a **gyorsulásmérővel** számol (25 mérés/másodperc, saját lépésfelismerővel: egy lépés
  egy csúcs a gyorsulásban, és csak 8 egymást követő, szabályos lépéstől kezdve számít, így a telefon felvétele nem
  lépés). Ez több akkumulátort fogyaszt; ha a telefonban van „jelentős mozgás” érzékelő, 3 perc nyugalom után a
  mérés szünetel, és mozgásra újraindul. A Beállításokban kikapcsolható.

## A játékok és a pontok

A Sétappont egy exportált `ContentProvider`-t ad a játékoknak (`hu.ulpifex.setapont.points`), amely csak a Mahjong
Nagyit és a NagyAnyaCsavart szolgálja ki: minden hívásnál ellenőrzi a hívó csomagnevét és aláíró tanúsítványát. A
költés atomi, és ugyanaz a vásárlás kétszer soha nem vonódik le. A játékok is ellenőrzik a Sétappont aláírását. A
részletes leírás és a játékokba bemásolható kliensosztály: [INTEGRACIO.md](INTEGRACIO.md),
[client/…/SetapontClient.kt](client/hu/ulpifex/setapont/client/SetapontClient.kt).

## Követelmények

Android 7.0 (API 24) vagy újabb. Álló helyzetben fut. Kipróbálva Android 9 és Android 17 emulátoron (az
emulátorban nincs lépésérzékelő: ott a gyorsulásmérős út és a szimulált lépések lettek kipróbálva).

## Telepítés

1. Töltsd le a `Setapont-<verzió>.apk` fájlt a [kiadások oldaláról](https://github.com/X1wer/Setapont/releases/latest).
2. Nyisd meg a telefonon; ha kéri, engedélyezd az „Ismeretlen alkalmazások telepítése” lehetőséget.
3. Első indításkor a „Kezdjük!” gomb után engedélyezd a **testmozgás** figyelését és az **értesítéseket**.
4. Az ikon felirata: **Sétappont**.

Az APK ellenőrzése: a kiadás melletti `SHA256SUMS` fájl. Az aláíró tanúsítvány SHA-256 ujjlenyomata:
`97c630e1a245c6c5244cb21278edd528aba760f8af6a6a969a07dd987376a593`

## Fordítás

- JDK 21 (pl. az Android Studio beépített JBR-je), Android SDK 37.
- Tesztek és debug APK: `./gradlew testDebugUnitTest assembleDebug`
- Műszeres tesztek (futó emulátoron, a debug APK-kkal): `app` – `RepositoryTest`; `probe` – `ProviderContractTest`
  (a pontszolgáltató egy másik appból, a játékok kliensével).
- Release APK: `./gradlew :app:assembleRelease` – aláírás csak a `RELEASE_KEYSTORE_FILE`, `RELEASE_KEYSTORE_PASSWORD`,
  `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` környezeti változókkal; ezek nélkül aláíratlan APK készül.
- Csak a debug buildben: lépésszimuláció a Beállítások alján, illetve adb-vel:
  `adb shell am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei steps 1000`

## Felépítés

- `core/` – tiszta Kotlin, JVM-tesztekkel: napok (`Days`), a számláló-kiolvasások különbsége újraindításkor és
  napváltáskor (`StepMath`), gyorsulásmérős lépésfelismerés (`StepDetector`), sorozat, elért célok, összesítés
  (`Stats`).
- `data/` – SQLite-adatbázis (napi lépések, pontnapló, beállítások), tranzakciókkal (`Repository`).
- `steps/` – érzékelők, előtérszolgáltatás, értesítések, újraindítás utáni indulás.
- `points/` – a játékok pontszolgáltatója és a hívók ellenőrzése.
- `ui/` – Jetpack Compose képernyők.
- `client/` – a játékokba bemásolandó kliens; `probe/` – próba-app (csak fejlesztéshez, nem kerül kiadásba).

## Licenc

[GPL-3.0](LICENSE). Az ikon és minden grafika saját készítésű, a forráskód része.
