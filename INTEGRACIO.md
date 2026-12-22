# Sétappont – a pontok használata a játékokban (integrációs leírás, 1. változat)

Ez a leírás a **Mahjong Nagyi** (`hu.ulpifex.mahjong`) és a **NagyAnyaCsavar** (`hu.ulpifex.nagyanyacsavar`)
fejlesztőinek szól: hogyan kérdezzék le és költsék el a Sétappont (`hu.ulpifex.setapont`, lépésszámláló) pontjait új
szintek megnyitására. A Sétappont kódja ehhez kész és tesztelt; a játékokba egy fájlt kell bemásolni, és néhány helyen
meghívni.

> **Név (2026-12-22):** a felhasználó kérésére az app látható neve **Sétappont** (szójáték: séta + app + pont). A
> játékok szövegeiben is így írjátok (pl. „Sétappont megnyitása”). A technikai azonosítók **nem változnak**: csomag
> `hu.ulpifex.setapont`, szolgáltató `hu.ulpifex.setapont.points`, aláíró, `SetapontClient` – a bemásolt kliens
> ettől nem lesz elavult (csak a megjegyzései írják a régi nevet).
>
> **Javítás (2026-12-22, a kliens 3. változata) – a `SetapontClient.kt`-t újra be kell másolni.** A
> `recoverPending()` eddig a `NOT_INSTALLED` és `NOT_ALLOWED` válaszra is elfelejtette a függő vásárlást: ha a
> Sétappont a következő induláskor épp frissült vagy nem volt elérhető, egy már lekönyvelt vásárlás elveszett (a pont
> lement, a szintek nem nyíltak). Most csak a `NOT_FOUND` (biztosan nem könyvelődött) felejti el, az
> `ALREADY_DONE` megnyitja a szinteket, minden más megtartja a következő próbára. Új:
> `SetapontLevelGate.hasPendingPurchase`. A használat nem változott. (A hibát a NagyAnyaCsavar chatje találta.)
>
> **Javítás (2026-12-22, a kliens 2. változata) – a `SetapontClient.kt`-t újra be kell másolni.** Az első változat a
> `ContentResolver.call`-lal hívott, amely stabil kapcsolatot tart a Sétappont folyamatához: ha az a hívás közben
> meghalt, az Android a játékot is leállította („depends on provider … in dying proc”). A kliens most instabil
> kapcsolatot használ (`acquireUnstableContentProviderClient` + `ContentProviderClient.call` + `close()`), így a játék
> életben marad, és a válasz `UNAVAILABLE` (a függő vásárlást a `recoverPending()` rendezi). A felület és a
> használat nem változott. (A hibát a Mahjong Nagyi chatje találta.)

## 1. A szabályok (a felhasználó döntése, 2026-12-22)

A felhasználó szavai szó szerint:

> Legyen 1000 lépés egy pont és egy pont old fel 10 szintet. A súgót egyelőre tegyük későbbi fejlesztési tervbe.
> 3. A pontokat lehet gyűjteni a lépésszámlálóban, az adott játék onnan vegye ki amikor felhasználódik. Naponta lehet
> kettő ingyenes szint. De lépésszámláló nélkül ne lehessen feloldani több szintet. Csak a napi 2-t.

Továbbá elfogadta: ami eddig nyitva volt, nyitva marad; a kész szinteket ingyen újra lehet játszani; a Vissza, az
Újra, a Keverés **és egyelőre a Súgó is ingyenes**; pontot költeni csak a játékos jóváhagyásával lehet (nagy
Igen/Nem kérdés).

| Szabály | Hol él |
|---|---|
| 1000 lépés = 1 pont, a napi cél (3000 lépés) elérése +2 pont | Sétappont |
| **1 pont = 10 új szint** (a következő tíz) | Sétappont mondja meg (`levelsPerPoint`, most 10) |
| Pontegyenleg, előzmények („Mahjong Nagyi: 41–50. szint, −1”) | Sétappont |
| Melyik szint van nyitva | **a játék** |
| **Naponta 2 ingyenes új szint, játékonként**, Sétappont nélkül is | **a játék** (a kliens `SetapontLevelGate` osztálya) |
| Sétappont nélkül **csak** a napi 2 nyílik, több nem | a játék |
| Előbb a napi ingyenes keret fogy, csak utána a pont | a játék |
| A már elért szintek nyitva maradnak (Mahjong: kb. 40.) | a játék, egyszer, az első indításkor |
| A kész szintek újrajátszása ingyenes | a játék |
| Súgó: egyelőre ingyenes (pontos súgó: későbbi terv) | – |

A szabályszámokat (lépés/pont, szint/pont, napi jutalom) a Sétappont Beállításaiban át lehet írni; a játék mindig a
Sétappont válaszából dolgozik, ezért ilyenkor a játékot nem kell frissíteni. A napi 2 ingyenes szint a játékban van
rögzítve (Sétappont nélkül is működnie kell).

## 2. Teendők a játékban

### 2.1. A kliens bemásolása

1. A Sétappont repójából a `client/hu/ulpifex/setapont/client/SetapontClient.kt` fájlt **változtatás nélkül** másold
   ide: `app/src/main/java/hu/ulpifex/setapont/client/SetapontClient.kt`. Csak az Android SDK-t használja, nem kell
   hozzá új függőség. Két osztály van benne:
   - `SetapontClient`: a Sétappont pontszolgáltatójának hívása, a Sétappont aláírásának ellenőrzésével;
   - `SetapontLevelGate`: a fenti szabályok a játék oldalán (nyitott szintek, napi 2 ingyenes, vásárlás 1 pontért,
     félbeszakadt vásárlás rendezése). Ajánlott ezt használni, hogy a két játék ugyanúgy viselkedjen.
2. Az `AndroidManifest.xml`-be (Android 11-től enélkül a játék nem látja a Sétappontot):

   ```xml
   <queries>
       <package android:name="hu.ulpifex.setapont" />
   </queries>
   ```

   Más engedély nem kell (INTERNET sem).

### 2.2. Indításkor

```kotlin
val gate = SetapontLevelGate(context)            // egy példány elég (pl. a ViewModelben)

// Háttérszálon (pl. withContext(Dispatchers.IO)):
gate.adoptOpenLevelsOnce(highestLevelPlayerCouldPlayNow) // csak a legelső híváskor hat
gate.recoverPending()                                    // egy félbeszakadt vásárlás rendezése
```

- `adoptOpenLevelsOnce(n)`: az eddig elért szintek átvétele. Add át azt a legmagasabb szintet, amelyet a játékos a
  frissítés előtt játszhatott (a Mahjongnál a mentett aktuális szint, kb. 40). **Csak az első hívás számít**, a
  későbbiek nem változtatnak semmit (különben minden indítás ingyen nyitna egy szintet).
- `recoverPending()`: ha a vásárlás közben a játék leállt, ez rendezi (lásd 4.3). Gyors, de háttérszálon hívd.

### 2.3. Amikor a játékos a következő szintre lépne

A „Következő szint” gombnál és a szintválasztóban:

```kotlin
val next = gate.unlockedUpTo + 1   // az első zárolt szint
when {
    gate.isOpen(level) -> startLevel(level)                    // nyitva (vagy kész szint újra): ingyen
    level != next -> Unit                                      // csak a sorban következőt lehet megnyitni
    gate.freeLeftToday() > 0 -> {                              // napi ingyenes keret: kérdés nélkül
        gate.openFreeLevel()
        showMessage("Ingyenes új szint. Ma még ${gate.freeLeftToday()} ingyenes szinted van.")
        startLevel(level)
    }
    else -> askToSpendPoint()                                  // lásd lent; háttérszálon: client.status()
}
```

`askToSpendPoint()` – a `SetapontClient(context).status()` (háttérszálon) eredménye szerint:

- `null` → a Sétappont nincs telepítve (vagy nem az eredeti): **nem nyílik több szint**. Üzenet: „Mára elfogytak az
  ingyenes szintek. Holnap újra lesz 2. A Sétappont lépésszámlálóval sétálva továbbiakat nyithatsz.”
- `balance < 1` → „Nincs elég pontod. Még `stepsToNextPoint` lépés kell a következő ponthoz. Addig a kész szinteket
  bármikor újra játszhatod.” (Esetleg gomb: „Sétappont megnyitása”: `client.openIntent()`.)
- `balance >= 1` → nagy kérdés (két nagy gomb):
  „**Megnyitod a következő `levelsPerPoint` szintet (`next`–`next+levelsPerPoint-1`.)? Ez 1 pontba kerül.
  Most `balance` pontod van.**” – Igen / Nem.
  Igen esetén háttérszálon: `val r = gate.buyLevels()`, és az eredmény szerint:

| `r.result` | Jelentés | Teendő |
|---|---|---|
| `OK` | 1 pont levonva, `r.firstLevel`–`r.lastLevel` nyitva | „Megnyílt a 41–50. szint. Maradt 3 pontod.” → indulhat |
| `ALREADY_DONE` | egy korábbi, félbeszakadt vásárlás most rendeződött; a szintek nyitva, **új pont nem fogyott** | mint az OK |
| `NOT_ENOUGH_POINTS` | közben elfogyott a pont (pl. a másik játékban) | „Nincs elég pontod.” |
| `NOT_INSTALLED`, `NOT_ALLOWED` | nincs Sétappont, vagy nem a valódi / nem fogad el; **vagy** egy korábbi, függő vásárlás most nem rendezhető (`gate.hasPendingPurchase` igaz) | „A Sétappont most nem érhető el. Próbáld újra egy kicsit később.” |
| `UNAVAILABLE` | a hívás megszakadt (pl. a Sétappont folyamata hívás közben leállt – a játék ettől nem omlik össze), az eredmény nem tudható | „Próbáld újra egy kicsit később.” – a vásárlás függőben marad, a következő `buyLevels()`/`recoverPending()` rendezi; **nem von le kétszer** |
| `BAD_REQUEST` | programhiba | naplózni |

A `buyLevels()` után a `gate.unlockedUpTo` már az új értéket mutatja; ugyanígy a szintválasztóban a `gate.isOpen(n)`
dönti el, mi zárolt. A kész szintek újrajátszásához nem kell semmi.

### 2.4. Szálkezelés

A `SetapontClient` minden hívása és a `buyLevels()`, `recoverPending()` **blokkol** (néhány ezredmásodperc, legfeljebb
kb. 1 s: a Sétappont lekérdezés előtt kiolvassa a lépésszámlálót). Főszálon ne hívd: `withContext(Dispatchers.IO)`.
Az `isOpen`, `unlockedUpTo`, `freeLeftToday`, `openFreeLevel`, `adoptOpenLevelsOnce` gyors (SharedPreferences), de
az `openFreeLevel`/`adoptOpenLevelsOnce` `commit()`-tal ír, ezért azt is jobb háttérszálon hívni.

### 2.5. Debug buildek

A kliens a játék **debug** buildjében magától elfogadja a gép debug-kulccsal aláírt Sétappontot is, a Sétappont debug
buildje pedig a játékok debug-aláírású példányait – így a közös emulátoros próba debug buildekkel is megy. A release
buildek csak a valódi kulcsokat fogadják el.

## 3. A felület (API 1) – ha valaki a kliens nélkül hívná

- Szolgáltató: `content://hu.ulpifex.setapont.points`, csak a `call(method, arg, extras)`; táblák nincsenek
  (`query` stb. nem ad semmit).
- **Instabil kapcsolattal hívd:** `contentResolver.acquireUnstableContentProviderClient("hu.ulpifex.setapont.points")`,
  azon `call(...)`, végül `close()`. A `ContentResolver.call` stabil kapcsolatot tart, és ha a Sétappont folyamata a hívás
  közben meghal, a rendszer a hívó játékot is leállítja. Instabil kapcsolatnál ilyenkor `DeadObjectException`
  (`RemoteException`) jön, ami „ismeretlen kimenetel” (a kliensben `UNAVAILABLE`).
- Minden válasz `Bundle`: `api` (Int, most 1), `result` (String, lásd lent), és metódustól függően további kulcsok.

| Metódus | Bemenet (extras) | Válasz (OK esetén) |
|---|---|---|
| `status` | – | `balance`, `levelsPerPoint`, `stepsPerPoint`, `stepsToNextPoint` (mind Int) |
| `spendLevels` | `requestId` (String, 8–64 db `A–Z a–z 0–9 _ -`), `firstLevel` (Int, 1…10 000 000) | `balance` (a levonás után), `firstLevel`, `levels` (ennyi szint nyílt, most 10) |
| `lookup` | `requestId` | `ALREADY_DONE` (+ `firstLevel`, `levels`, `balance`) vagy `NOT_FOUND` |

`result` értékei: `OK`, `ALREADY_DONE`, `NOT_ENOUGH_POINTS`, `NOT_FOUND`, `NOT_ALLOWED`, `BAD_REQUEST`,
`UNKNOWN_METHOD`.

- A `spendLevels` mindig **pontosan 1 pontot** von le, és megmondja, hány szint nyílt érte.
- Ugyanaz a `requestId` ugyanattól a játéktól **csak egyszer** könyvelődik: az ismételt hívás `ALREADY_DONE`-t ad az
  első könyvelés szintjeivel, és nem von le újra. Két játék azonos azonosítója két külön vásárlás.
- A költés atomi: egy SQLite-tranzakcióban, egy zár alatt történik az egyenleg ellenőrzése és a levonás; párhuzamos
  hívások sem visznek negatívba (tesztelve: 20 szál 5 pontra → pontosan 5 sikeres; 10 szál ugyanazzal az azonosítóval
  → pontosan 1 könyvelés).

## 4. Biztonság

### 4.1. A Sétappont ellenőrzi a hívót

A három app különböző kulccsal van aláírva, ezért `signature` szintű engedély nem használható. A szolgáltató
engedély nélkül exportált, de **minden hívásnál** saját maga azonosítja a hívót: `Binder.getCallingUid()` →
`PackageManager.getPackagesForUid()` → a csomagnév és az aláíró tanúsítvány SHA-256-ja egy rögzített listán:

| App | Csomag | Aláíró tanúsítvány SHA-256 |
|---|---|---|
| Mahjong Nagyi | `hu.ulpifex.mahjong` | `15e79b9b2b9633c9d75a226d03edb489d3f013df3410df58d45aba2616a07dde` |
| NagyAnyaCsavar | `hu.ulpifex.nagyanyacsavar` | `7c2d5cd3f7d736a05a55eb1ee14d0d503c72d091bada15b29ac92272638633fe` |

Android 9-től `PackageManager.hasSigningCertificate(..., CERT_INPUT_SHA256)`, Android 7–8.1 alatt
`GET_SIGNATURES` (pontosan egy aláíróval). Bárki más – például az `adb shell content call` – csak
`result=NOT_ALLOWED`-ot kap, egyenleget sem. (Debug buildben a lista kiegészül a debug-kulccsal aláírt
játékokkal és a próba-appal.)

### 4.2. A játék ellenőrzi a Sétappontot

A kliens hívás előtt megnézi, hogy a `hu.ulpifex.setapont.points` szolgáltató a `hu.ulpifex.setapont` csomagé-e, és
hogy annak aláírója a Sétappont kulcsa:

- **Sétappont aláíró tanúsítvány SHA-256: `97c630e1a245c6c5244cb21278edd528aba760f8af6a6a969a07dd987376a593`**
- (csak debug buildben: a fejlesztőgép debug-kulcsa, `c22d23a3a273b737b51f98cf253488b9ad6edd3a19f9a6a53c30dc7cbfad067e`)

Ha nem egyezik, a kliens úgy viselkedik, mintha a Sétappont nem lenne telepítve (`NOT_INSTALLED`).

### 4.3. Vásárlás, amely nem vonhat le kétszer

A `SetapontLevelGate.buyLevels()` menete:
1. új `requestId` (UUID), és ezt **a hívás előtt** `commit()`-tal elmenti;
2. `spendLevels(requestId, első zárolt szint)`;
3. `OK`/`ALREADY_DONE` → megnyitja a szinteket, törli a függő azonosítót (egy írással);
   a `spendLevels` közvetlen elutasítása (`NOT_ENOUGH_POINTS`, `NOT_INSTALLED`, `NOT_ALLOWED`, `BAD_REQUEST`) → törli
   (ilyenkor biztosan nem könyvelődött); `UNAVAILABLE` → megtartja.

Ha a játék a 2. és 3. lépés között leáll, a következő `recoverPending()` a `lookup`-pal megnézi, és **csak határozott
válaszra** változtat:
- `ALREADY_DONE` (lekönyvelve) → megnyitja a szinteket, új levonás nélkül;
- `NOT_FOUND` (biztosan nem könyvelődött) → elfelejti (nem vásárol a játékos újabb jóváhagyása nélkül);
- minden más (`NOT_INSTALLED`, `NOT_ALLOWED`, `UNAVAILABLE`, `BAD_REQUEST` – pl. a Sétappont épp frissül vagy nem
  érhető el) → **megtartja**, mert a pont már lemehetett; a következő indításkor vagy vásárláskor újra megnézi.

Függő vásárlás mellett új vásárlás nem indul: a `buyLevels()` ilyenkor előbb a régit rendezi, és ha az most nem
dönthető el, a régi eredményét adja vissza („Próbáld újra egy kicsit később.”); a `gate.hasPendingPurchase` ezt
mutatja.

### 4.4. Ami nincs

Nincs internet, a pontok a telefonon maradnak. A játék nem lát lépésszámot vagy előzményt, csak az egyenleget és a
szabályokat; pontot adni, visszaadni nem tud, csak 1 pontot elkölteni a játékos jóváhagyásával.

## 5. Kipróbálás

- Szükséges: a Sétappont **debug** APK-ja az emulátoron (a debug build fogadja el a debug-aláírású játékokat, és
  ebben van a lépésszimuláció).
- Lépések és pontok szimulálása adb-vel (csak debug build):

  ```
  adb shell am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei steps 3000
  adb shell am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei steps 3500 --ei daysAgo 1
  adb shell am broadcast -a hu.ulpifex.setapont.debug.GIFT -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei points 5
  ```

  (A Sétappont Beállításainak alján, debug buildben gombok is vannak: +100 / +1000 / +3000 lépés.)
- Hogy a hívó elutasítás működik: `adb shell content call --uri content://hu.ulpifex.setapont.points --method status`
  → `result=NOT_ALLOWED`.
- A Sétappont repójában a `probe` modul egy kis próba-app, amely pontosan ezt a klienst használja; a
  `ProviderContractTest` (11 teszt) ezen keresztül ellenőrzi a felületet egy másik appból (köztük azt is, hogy ha a
  Sétappont folyamata hívás közben leáll – `run-as … kill -s STOP`, majd `KILL` –, a hívó app életben marad, a válasz
  `UNAVAILABLE`, és a vásárlás nem könyvelődött; és hogy ha a Sétappont egy ideig nincs meg – `pm disable-user` –, a
  már lekönyvelt függő vásárlás megmarad, új nem indul, és visszakapcsolás után a szintek új pont nélkül nyílnak):
  `adb shell am instrument -w hu.ulpifex.setapont.probe.test/androidx.test.runner.AndroidJUnitRunner`.

## 6. Ellenőrzőlista a játékokhoz

- [ ] `SetapontClient.kt` változatlanul bemásolva, `<queries>` a manifestben.
- [ ] Indításkor: `adoptOpenLevelsOnce(<eddigi legmagasabb játszható szint>)`, `recoverPending()` (háttérszálon).
- [ ] A következő zárolt szintnél: előbb a napi ingyenes (2), utána Igen/Nem kérdés 1 pontért (10 szint).
- [ ] Sétappont nélkül csak a napi 2 ingyenes nyílik, és erről érthető üzenet van.
- [ ] A szintválasztó a `gate.isOpen(n)` szerint mutatja a zárolt szinteket; kész szint ingyen újrajátszható.
- [ ] Vissza, Újra, Keverés, Súgó: változatlanul ingyenes.
- [ ] TalkBack: a kérdés és a gombok felolvashatók („Igen, megnyitom 1 pontért”, „Nem”).
- [ ] Magyar és angol szöveg.

## 7. Később (nem része az 1. változatnak)

- Pontért kérhető súgó (a felhasználó „későbbi fejlesztési tervbe” tette). Új metódusként jön majd (pl. `spendHint`,
  `api` = 2), a mostani metódusok változatlanok maradnak; a régi kliens tovább működik.
