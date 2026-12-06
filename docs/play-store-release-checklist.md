# Fotometr – Checklist pro vydání na Google Play

Všechny úpravy pro Google Play jsou připraveny na větvi **`play-store-release`** (původní verze zůstává nedotčená na `main` / tagu `pre-playstore`).

---

## 1. Vygenerování podpisového klíče (Upload Keystore)
Spusť jednou v PowerShellu v kořenu projektu (ulož `.jks` mimo projekt na bezpečné místo a zálohuj heslo – **bez klíče nelze vydávat aktualizace**, pokud nezapneš Play App Signing reset):

```powershell
keytool -genkey -v -keystore "$env:USERPROFILE\fotometr-upload.jks" `
  -keyalg RSA -keysize 2048 -validity 10000 -alias fotometr_upload
```

---

## 2. Nastavení `local.properties` (nikdy nekomitovat do Gitu)
Po ověření účtu v Google Play Console a vytvoření karty aplikace doplň do `local.properties`:

```properties
# Veřejný RSA klíč z Play Console -> Zpeněžení -> Nastavení zpeněžení (Licencování)
PLAY_BILLING_PUBLIC_KEY=MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8A...

# URL na hostovanou stránku docs/privacy-policy.html (např. GitHub Pages)
PRIVACY_POLICY_URL=https://tvoje-jmeno.github.io/fotometr/privacy-policy.html

# Podpisový klíč pro release .aab
FOTOMETR_KEYSTORE_FILE=C:/Users/domin/fotometr-upload.jks
FOTOMETR_KEYSTORE_PASSWORD=TVOJE_HESLO
FOTOMETR_KEY_ALIAS=fotometr_upload
FOTOMETR_KEY_PASSWORD=TVOJE_HESLO
```

---

## 3. Nastavení v Google Play Console
1. **Vytvoř aplikaci**:
   - Název: **`Fotometr – Půdorys bytu`** (ikona v telefonu zůstává `Fotometr`).
   - Výchozí jazyk: Čeština (doporučeno přidat i Angličtinu).
   - Typ: Aplikace, **Zdarma** (s jednorázovým nákupem uvnitř).
2. **Založ jednorázový produkt (In-app product)**:
   - Menu *Zpeněžení → Produkty → Produkty v aplikaci → Vytvořit produkt*.
   - **ID produktu (přesně takto):** `fotometr_pro_unlock`
   - Název: `Fotometr – Plná verze natrvalo`
   - Popis: `Neomezený počet bytů, místností a exportů do PDF a DXF. Jednorázová platba bez předplatného.`
   - Cena: např. **25 Kč / $0.99** (aktivuj produkt!).
3. **Zkopíruj RSA klíč**:
   - Menu *Zpeněžení → Nastavení zpeněžení → Licencování* → zkopíruj Base64 RSA veřejný klíč do `local.properties` (`PLAY_BILLING_PUBLIC_KEY`).
4. **Sestav podepsaný `.aab` balíček**:
   ```powershell
   .\gradlew.bat testDebugUnitTest
   .\gradlew.bat bundleRelease
   ```
   Výstup: `app\build\outputs\bundle\release\app-release.aab`
5. **Karta aplikace & formuláře**:
   - **Zásady ochrany soukromí**: vlož URL na `docs/privacy-policy.html`.
   - **Bezpečnost dat (Data safety)**: aplikace **nesbírá ani nesdílí** žádná uživatelská data (vše je offline).
   - **Reklamy**: Ne, aplikace neobsahuje reklamy.
   - **Věkové hodnocení (IARC)**: vyplň dotazník (vyjde PEGI 3).
   - **Grafika**: ikona `512×512 px`, banner `1024×500 px`, min. 2 (ideálně 4–6) screenshotů z telefonu.
6. **Test platby nanečisto**:
   - V *Nastavení → Testování licencí* přidej svůj Gmail jako testera.
   - Nahraj `.aab` do **Interního testování (Internal testing)**, nainstaluj z testovacího odkazu a vyzkoušej nákup za 0 Kč testovací kartou Google Play.
7. **Uzavřený test (pro osobní účty)**:
   - Před publikací do produkce pozvi min. **12 testerů po dobu 14 dnů** v *Uzavřeném testování (Closed testing)*.

---

## 4. Návrh textů pro Google Play Store

### Krátký popis (max. 80 znaků)
> Zméř místnosti přes AR kameru nebo 2D, slož půdorys bytu a exportuj PDF/DXF.

### Dlouhý popis (CZ)
> **Fotometr** je rychlá a férová offline aplikace pro měření místností a tvorbu přehledných půdorysů bytu – bez registrace, bez reklam a bez měsíčního předplatného.
>
> **Co Fotometr umí:**
> • **AR měření kamerou (ARCore)** – projdi rohy místnosti a získej rozměry stěn i výšku stropu.
> • **Přesný 2D editor v milimetrech** – klepni na libovolnou stěnu a dolaď délku na milimetr přesně, přidej dveře, okna, radiátory, niky nebo sloupy.
> • **Skládání celého bytu** – přisouvej místnosti k sobě s magnetickým napojením společných dveří a příček.
> • **Profesionální export PDF a DXF** – vícestránkový PDF výkres (celý byt + detail každé místnosti) i CAD soubor DXF s vrstvami.
> • **100% offline** – žádný účet, žádné odesílání fotek na server.
>
> **Férová cena bez předplatného:**
> Vyzkoušej si zdarma kompletní 1 byt (až 3 místnosti) včetně 1 exportu do PDF/DXF. Pokud se ti aplikace líbí, jednorázovou symbolickou platbou odemkneš neomezený počet bytů, místností i exportů natrvalo.
