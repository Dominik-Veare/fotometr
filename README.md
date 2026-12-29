# Fotometr

Aplikace pro Android, která zaměří místnosti kamerou telefonu, složí z nich půdorys bytu a vyexportuje ho do PDF, DXF nebo PNG. Funguje bez účtu, bez reklam a zdarma.

*Fotometr is a free, offline Android app that measures rooms with the phone camera (ARCore) or by hand, assembles them into a dimensioned floor plan and exports PDF, DXF and PNG. The app is in English and Czech.*

![AR měření, plán bytu, editor místnosti, úprava stěny a 3D náhled](docs/images/app.png)

<sub>Obrazovka AR měření je na obrázku nad kreslenou scénou, ne nad záběrem kamery.</sub>

## Co umí

- **Měření kamerou (AR):** rohy místnosti, výška stropu, dveře a okna. Roh zakrytý nábytkem dopočítá ze dvou bodů na každé stěně.
- **Měření bez AR:** místnost ze šablony (obdélník, tvar L nebo T) a přesné délky v milimetrech. „Přeměřit“ tě provede stěnu po stěně s metrem nebo laserem.
- **Vybavení stěn:** dveře, okna, radiátory, výklenky, zásuvky, vypínače, voda, odpad a plyn, k tomu sloupy v místnosti.
- **Celý byt:** místnosti se k sobě přichytávají a sdílené dveře se počítají jednou. Plán si prohlédneš i ve 3D.
- **Fotky a poznámky:** libovolný počet fotek k místnosti i ke konkrétní stěně.
- **Údaje o zakázce:** klient, adresa, datum a poznámka, které se tisknou do PDF.
- **Záloha:** všechny projekty i s fotkami v jednom souboru.

## Exporty

![První strana PDF a pohledy na stěny](docs/images/pdf.png)

<sub>Klient a adresa na ukázce jsou smyšlené.</sub>

| Formát | Obsah |
| --- | --- |
| **PDF** (A4, A3) | celý byt s tabulkou a legendou, okótovaný detail každé místnosti, pohledy na stěny s výškami, fotky |
| **DXF** (mm nebo m) | výkres ve formátu R12 s vrstvami `WALLS`, `DOORS`, `WINDOWS`, `ELEMENTS`, `OUTLETS`, `DIMENSIONS`, `TEXT` |
| **PNG** | celý byt jako obrázek |

## Přesnost

Měření kamerou je orientační, počítej s odchylkou 1–3 cm. Rozměry, podle kterých se bude vyrábět nebo stavět, ověř metrem nebo laserem a v aplikaci je oprav.

## Požadavky

- Android 8.0 nebo novější.
- Pro měření kamerou [telefon s podporou ARCore](https://developers.google.com/ar/devices) a Služby Google Play pro AR. Na ostatních telefonech funguje všechno kromě AR.

## Instalace

Stáhni soubor APK z [posledního vydání](https://github.com/Dominik-Veare/fotometr/releases), otevři ho v telefonu a povol instalaci z tohoto zdroje.

## Sestavení

Potřebuješ JDK 17 a Android SDK 36. Nejjednodušší je projekt otevřít v Android Studiu. Z příkazové řádky (ve Windows `.\gradlew.bat` místo `./gradlew`):

```bash
./gradlew assembleDebug
```

APK najdeš v `app/build/outputs/apk/debug/app-debug.apk`. Testy spustíš takto:

```bash
./gradlew testDebugUnitTest
```

<details>
<summary>Podepsaná verze (release)</summary>

`assembleRelease` a `bundleRelease` potřebují podpisový klíč. Údaje patří do `local.properties` nebo do proměnných prostředí se stejnými názvy, nikdy do Gitu:

```properties
FOTOMETR_KEYSTORE_FILE=/cesta/ke/klici.jks
FOTOMETR_KEYSTORE_PASSWORD=...
FOTOMETR_KEY_ALIAS=...
FOTOMETR_KEY_PASSWORD=...
```

</details>

## Kód

Kotlin, Jetpack Compose, ARCore a vlastní vykreslování v OpenGL ES. Data jsou v SQLite přímo v telefonu.

| Složka v `app/src/main/kotlin/cz/fotometr/app` | Obsah |
| --- | --- |
| `domain` | datový model, geometrie a exporty |
| `data` | databáze, fotky a zálohy |
| `ui` | obrazovky, AR měření a ikony |

Pravidla pro vývoj a podrobnější popis architektury jsou v [AGENTS.md](AGENTS.md).

## Soukromí

Aplikace nemá server ani analytiku a projekty ani fotky nikam neposílá. Ven se dostane jen to, co sám vyexportuješ, a případně systémová záloha Androidu na tvém účtu Google. Měření kamerou běží přes Služby Google Play pro AR, které provozuje Google podle [svých zásad](https://policies.google.com/privacy). Celé zásady najdeš v aplikaci v nabídce „O aplikaci & soukromí“ a v souboru [docs/privacy-policy.html](docs/privacy-policy.html).

## Chyby a nápady

Napiš je do [Issues](https://github.com/Dominik-Veare/fotometr/issues). U chyby pomůže model telefonu, verze Androidu a postup, jak ji vyvolat.

## Licence

[MIT](LICENSE). Kód můžeš volně používat, upravovat i šířit, když u něj necháš text licence.
