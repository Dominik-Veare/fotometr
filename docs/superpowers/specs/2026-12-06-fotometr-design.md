# Fotometr – Design Document

**Datum:** 2026-12-06  
**Stav:** Návrh k schválení  
**Velikost práce:** Projekt (plný návrh)

---

## 1. Záměr a účel (Intent & Why)

**Fotometr** je offline Android aplikace pro zaměřování interiérů pomocí fotoaparátu a senzorů telefonu. Uživatel změří jednotlivé místnosti (délky stěn, výšku stropu, umístění oken, dveří a dalších trvalých prvků), poskládá je do jednoho celkového půdorysu bytu, získá přesné technické okótování a výsledný plán vyexportuje jak pro běžné sdílení/tisk (**PDF**), tak pro další práci v CAD programech (**DXF**).

---

## 2. Cíle, ne-cíle a anti-cíle

### Cíle (Goals)
1. **Zaměření místnosti přes ARCore:**
   - Zaměření rohů podlahy do uzavřeného polygonu → výpočet délek všech stěn, úhlů a podlahové plochy ($m^2$).
   - Zaměření výšky stropu (bod na podlaze / referenční rovina podlahy → bod na stropě).
   - Zaměření a umístění trvalých prvků na stěnách i v prostoru: **dveře**, **okna**, **radiátory**, **sloupy**, **výklenky**, **jiný pevný prvek** (vlastní název). U prvků na stěně se eviduje šířka, výška, vzdálenost od rohu stěny a případně výška parapetu (u oken/radiátorů).
2. **Přesné ruční doladění (Manual Override & 2D Edit):**
   - Každý naměřený rozměr (délka stěny, výška stropu, poloha a velikost okna/dveří) lze po změření ručně upravit na milimetr (např. po ověření laserovým metrem).
   - Volitelné přichytávání úhlů (např. na 90° / 45°), aby se eliminovala drobná AR nepřesnost u pravoúhlých místností.
   - Možnost vytvořit nebo upravit místnost i čistě v 2D bez AR (záložní režim pro starší telefony bez ARCore a pro rychlé opravy).
3. **Sdružování místností do jednoho bytu (2D editor bytu):**
   - Projekt = **Byt / Objekt**, obsahující libovolný počet místností.
   - 2D plátno s možností posouvat, otáčet a přichytávat (snap) jednotlivé místnosti k sobě podle sdílených stěn nebo dveří, s nastavitelnou tloušťkou příčky.
4. **Přesné kótování:**
   - Přehledné stavební kóty: délky jednotlivých stěn, polohy a šířky otvorů (oken/dveří), celkové vnější rozměry, popisky místností (název, plocha v $m^2$, světlá výška stropu).
5. **Duální export:**
   - **PDF výkres** (případně i PNG náhled) – čistý, tisknutelný okótovaný půdorys s měřítkem, tabulkou místností (plocha, výška stropu) a legendou prvků.
   - **DXF soubor** – validní vektorový výkres (AutoCAD kompatibilní) s oddělenými hladinami (`WALLS`, `DOORS`, `WINDOWS`, `ELEMENTS`, `DIMENSIONS`, `TEXT`) v reálných metrických jednotkách.
6. **Plně offline provoz a lokální ukládání:**
   - Všechny projekty a místnosti jsou uloženy lokálně v zařízení, kdykoli znovu otevřitelné a upravitelné.

### Ne-cíle (Non-Goals – mimo rozsah v1)
- Verze pro iOS.
- Cloudová synchronizace, uživatelské účty, sdílení v reálném čase.
- Kontinuální procházení celým bytem v jedné AR relaci přes dveře (vědomě se mu vyhýbáme kvůli driftu ARCore bez LiDARu).
- Fotorealistický 3D model, texturování stěn nebo export do 3D formátů (OBJ/glTF/IFC).

### Anti-cíle (Co by znamenalo selhání, i kdyby kód fungoval)
- Překrývající se, nečitelné kóty v PDF nebo v 2D náhledu.
- Nemožnost opravit nepřesný AR bod – pokud AR ujede o 3 cm a uživatel musí měřit celou místnost znovu, aplikace je v praxi nepoužitelná.
- Rozbitý DXF export, který nejde čistě otevřít v AutoCADu, LibreCADu nebo SketchUpu.

---

## 3. Omezení a prostředí (Constraints)

- **Platforma:** Nativní Android, Kotlin, Jetpack Compose, `minSdk = 26` (Android 8.0+), `targetSdk = 35`.
- **AR a senzory:** Google ARCore SDK (+ ARCore Depth API tam, kde ho hardware podporuje; na zařízeních bez Depth API standardní ARCore plane detection + hit-test).
- **Jazyk aplikace:** Uživatelské rozhraní v **češtině** (přes standardní Android string resources pro snadnou rozšiřitelnost), zdrojový kód a identifikátory v angličtině.
- **Jednotky:** Metrický systém (interně uloženo v milimetrech pro bezchybnou matematiku a CAD; zobrazení v UI v metrech na 2 desetinná místa, např. `3,45 m`, s možností přepnout na `cm` nebo `mm`).
- **Vývojové prostředí:** Na aktuálním PC zatím není nainstalováno JDK ani Android SDK (je zde Git a Node.js). Projekt bude používat standardní Gradle Wrapper, ale pro lokální sestavení APK bude nutné doinstalovat JDK 17+ a Android SDK (nebo Android Studio).

---

## 4. Zvažované přístupy (Approaches)

1. **Nativní Android (Kotlin + Jetpack Compose + Google ARCore + Depth API)** — **VYBRÁNO UŽIVATELEM**
   - *Princip:* Přímá integrace ARCore pro 3D měření místnosti po místnosti + vlastní 2D Compose Canvas editor pro skládání bytu + nativní PDF (`PdfDocument`) a čistě Kotlin DXF generátor.
   - *Kompromisy:* Pouze Android; vyžaduje ARCore pro kamerové měření (vykompenzováno záložním 2D ručním režimem).
   - *Proč vyhrál:* Nejvyšší přesnost a stabilita AR na Androidu, žádná zbytečná mezivrstva pro kameru a 3D geometrii, 100% offline.
2. **Flutter (Dart + nativní ARCore bridge)** — *Zamítnuto*
   - *Kompromisy:* AR vrstva by se stejně musela psát nativně v Kotlinu a propojovat přes platform channels, což přináší zbytečnou složitost bez požadavku na iOS.
3. **Čistá kamera + IMU (akcelerometr/gyroskop + trigonometrie) bez ARCore** — *Zamítnuto jako hlavní motor*
   - *Kompromisy:* Chyba měření běžně 15–30 cm, nemožnost přesně zaměřit otvory na stěnách – v rozporu s požadavkem na přesné kótování.

---

## 5. Rozhodnutí uživatele vs. návrhy architekta

### Přímo rozhodnuto uživatelem
- Výstupem je půdorys místnosti s jednotlivými délkami stěn, výškou stropu a umístěním oken, dveří a dalších trvalých prvků.
- Sdružování více místností do jednoho bytu.
- Přesné kótování.
- Export do **obou** formátů: **PDF** (sdílení/tisk) i **DXF** (CAD).
- Technologie: **Varianta 1 – Nativní Android (Kotlin + Jetpack Compose + ARCore)**.

### Moje návrhy (My Calls – k potvrzení uživatelem)
- **Měření po místnostech + 2D skládání bytu:** Místo jedné dlouhé AR procházky celým bytem (která na Androidu bez LiDARu ujíždí v průchodech dveřmi) se každá místnost zaměří samostatně (vždy vnitřní světlé rozměry) a pak se v 2D editoru přicvakne k ostatním.
- **Ruční úprava délky stěny v uzavřeném polygonu:**
  - U pravoúhlých (ortogonálních) místností změna délky jedné stěny automaticky posune protilehlou/navazující stěnu tak, aby zůstaly zachovány pravé úhly (místnost se nedeformuje na lichoběžník).
  - U obecných (nepravoúhlých) místností posune koncový bod stěny podél její osy.
  - V 2D editoru místnosti půjde navíc ručně přetahovat vrcholy a přidávat/mazat rohy (pro opravu špatně zaměřeného AR bodu).
- **Topologie bytu, příčky a sdílené dveře:**
  - Každá místnost zůstává samostatný uzavřený polygon (vnitřní líc stěn), kolem kterého se vykresluje tloušťka zdiva (výchozí `150 mm` vnitřní příčky, volitelně upravitelná po jednotlivých stěnách, např. `300 mm` pro obvodovou zeď).
  - Při přicvaknutí dvou místností k sobě drží editor mezeru rovnou tloušťce příčky. Pokud jsou na sdílené stěně dveře zaměřené z obou stran, uživatel je může jedním klepnutím spárovat jako **sdílené dveře**, aby se v legendě a v DXF nepočítaly dvakrát.
  - Po pozdější úpravě rozměru jedné místnosti zůstanou ostatní místnosti na svém místě (uživatel je případně jedním tahem znovu přicvakne).
- **Ruční 2D zadání místnosti (bez AR):** Kombinace rychlých **šablon** (Obdélník, L-tvar, T-tvar se zadáním délek stěn) + plná možnost následně upravovat/přidávat rohy na 2D mřížce.
- **Rozvržení PDF exportu:** **Vícestránkové PDF** (výchozí A4, volitelně A3) – **Strana 1** obsahuje celkový okótovaný půdorys bytu (s automatickým standardním měřítkem, např. 1:50 / 1:100, nebo ruční volbou měřítka), tabulku místností (název, plocha $m^2$, výška stropu) a legendu prvků; **další strany** obsahují detailní okótování každé jednotlivé místnosti (vč. přesných vzdáleností oken/dveří od rohů), aby se kóty ani u velkého bytu nikdy nepřekrývaly.
- **Interní jednotky v mm, DXF v mm:** V ČR/EU je stavební CAD standard v milimetrech (případně přepínatelně v metrech při exportu); interní ukládání v mm zamezí zaokrouhlovacím chybám.
- **Typy trvalých prvků a vliv na plochu ($m^2$):**
  - Prvky na stěně: `Dveře` (šířka, výška, směr otevírání), `Okno` (šířka, výška, výška parapetu), `Radiátor` (šířka, výška, výška od podlahy), `Výklenek` (šířka, výška, hloubka, výška od podlahy – pokud sahá až k podlaze, přičítá se k ploše místnosti), `Jiný prvek` (volný název).
  - Prostorové prvky uvnitř místnosti: `Sloup` (obdélníkový `šířka × hloubka` nebo kruhový `průměr` – jeho půdorysná plocha se odečítá z čisté podlahové plochy místnosti).
- **Pravý úhel (Auto-orthogonalize):** Po uzavření polygonu v AR aplikace nabídne jedním klepnutím narovnání stěn blízkých 90° (tolerance ±5°).
- **Datové úložiště:** Lokální SQLite databáze přes Android Room (projekty/byty, místnosti, stěny, prvky) + export/sdílení přes systémový Android Share Sheet (`FileProvider`).

---

## 6. Hlavní obrazovky a tok uživatele

1. **Seznam projektů (Byty):** Přehled uložených bytů/objektů, vytvoření nového projektu, počet místností, celková plocha.
2. **Detail bytu – 2D půdorys a editor:**
   - Interaktivní 2D plátno celého bytu (zoom, pan, rotace místností, přichytávání ke stěnám/dveřím).
   - Přepínání zobrazení kót a popisků.
   - Tlačítko **+ Přidat místnost** (AR měření / Ruční 2D zadání).
   - Tlačítko **Export** (PDF / DXF).
3. **AR Měření místnosti:**
   - Krok 1: Naskenování podlahy → klepáním umístit rohy místnosti → uzavřít polygon (živé zobrazení délek stěn).
   - Krok 2: Zaměření výšky stropu (namíření na strop nad podlahou).
   - Krok 3: Přidání oken, dveří a prvků na stěny (výběr typu prvku → označení dvou protilehlých rohů na stěně) – lze přeskočit a doplnit později v 2D.
   - Krok 4: Souhrn a uložení místnosti (název místnosti, volitelné narovnání úhlů, přímý přechod do 2D úprav).
4. **Detail / 2D Editor místnosti:**
   - Klepnutí na stěnu → úprava přesné délky, přidání/úprava okna, dveří nebo prvku na této stěně.
   - Úprava výšky stropu a názvu místnosti.
5. **Export dialog:**
   - Výběr formátu (PDF / DXF), volba jednotek pro DXF (mm / m), náhled a sdílení přes Android Share Sheet nebo uložení do Dokumentů/Stažených souborů.

---

## 7. Co zůstává na implementátorovi (Left to the Builder)

- Přesná struktura modulů/balíčků, volba DI frameworku (Hilt / manuální DI) a konkrétní stabilní verze Gradle knihoven.
- Technická implementace ARCore vykreslování (např. OpenGL ES / SceneView pro zaměřovací kříž, 3D linie a popisky v kameře).
- Přesný algoritmus pro vyhýbání se kolizím popisků kót v 2D Canvasu a v PDF.
- Konkrétní detaily zápisu DXF (ASCII DXF R12 nebo R2000 – `ENTITIES` sekce s `LWPOLYLINE`/`LINE`, `ARC` pro dveře, `TEXT`/`DIMENSION` vrstvy).
- Návrh unit testů (geometrie polygonu, výpočet plochy, ortogonalizace, přepočet souřadnic při skládání místností, validace generovaného DXF výstupu).
