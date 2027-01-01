# Gora Monetization Guide (AdMob + Google Play Billing)

Gora ships with **working AdMob (Banner, Native, Rewarded)** and **Google Play Billing v7 ("Gora Pro" subscription)** code using safe **TEST** identifiers so you can build and test immediately without risking policy violations.

---

## 1. Switching AdMob from Test IDs to Production IDs

> **Never click your own live ads.** Keep test IDs during development and only swap to real IDs right before releasing.

1. Create an account at [admob.google.com](https://admob.google.com).
2. Add your Android app (`com.gora.vpn`) and create 3 ad units:
   - **Banner** (used at the bottom of Settings)
   - **Native Advanced** (embedded mid-list in Servers)
   - **Rewarded** (unlocks the *Fast/Turbo* endpoint pool for 3 hours)
3. Update these two files:
   - `app/src/main/AndroidManifest.xml` — replace `ca-app-pub-3940256099942544~3347511713` with your real **AdMob App ID**.
   - `app/src/main/java/com/gora/vpn/monetization/AdMobManager.kt` — replace the 3 constants inside `AdUnitIds`:
     - `BANNER` (currently `ca-app-pub-3940256099942544/6300978111`)
     - `NATIVE` (currently `ca-app-pub-3940256099942544/2247696110`)
     - `REWARDED` (currently `ca-app-pub-3940256099942544/5224354917`)

### Host `app-ads.txt` (Required for Verified Ad Demand)

1. Put the domain you list in your Google Play Store **Developer Website** (e.g., `https://gora-vpn.pages.dev`).
2. Create a plain-text file named `app-ads.txt` at the root of that site (`https://gora-vpn.pages.dev/app-ads.txt`):
   ```text
   google.com, pub-XXXXXXXXXXXXXXXX, DIRECT, f08c47fec0942fa0
   ```
   *(Replace `pub-XXXXXXXXXXXXXXXX` with your actual AdMob Publisher ID.)*
3. Cloudflare Pages / GitHub Pages serves this over HTTPS for **$0/month**.

---

## 2. AdMob Account & Payment Setup

1. **Identity & Address Verification (PIN):**
   - Once your earnings reach the verification threshold (typically **$10 USD** equivalent), Google mails a **6-digit PIN** postcard to your physical payment address.
   - Enter the PIN in AdMob → **Payments → Verification check** before the deadline to avoid ad-serving suspension.
   - Ensure your legal name and street address match a government ID and bank account.
2. **Payment Threshold:**
   - Standard AdMob minimum payout threshold is **$100 USD** (or local currency equivalent). Payouts are issued monthly between the 21st and 26th once your balance meets the threshold and all holds are cleared.
3. **Bank Wire / SWIFT Details:**
   - In AdMob → **Payments → Payment info → Add payment method**, choose **Wire transfer to bank account** (or EFT where supported).
   - Provide: Account holder name (exact match), Bank name, Account number / IBAN, **SWIFT/BIC code**, and any intermediary bank SWIFT if required by your local bank.
4. **Tax Info:**
   - Submit the applicable US tax form (e.g., **W-8BEN** for non-US individuals) inside AdMob Payments to avoid maximum backup withholding on US-sourced ad revenue.

---

## 3. Google Play Billing ("Gora Pro" Subscription) Setup

1. In **Google Play Console** → open your app (`com.gora.vpn`) → **Monetize → Products → Subscriptions**.
2. Create a subscription with Product ID:
   ```text
   gora_pro_monthly
   ```
   *(This exact ID matches `BillingManager.PRODUCT_ID_GORA_PRO`.)*
3. Add a base plan (e.g., Monthly auto-renewing, set prices per country) and **Activate** it.
4. Add your Google account email under **Setup → License testing** so you can test subscriptions without real charges.
5. **Play Console Payments Profile:**
   - Go to **Play Console → Setup → Payments profile** and link a Merchant Profile.
   - Provide business/individual identity info, tax form, and a bank account supporting international payouts.
   - Note: Google Play takes a **15% service fee** on auto-renewing subscriptions (eligible developers).

---

## 4. Honest Country-Availability Limits (Very Important)

Both **Google AdMob** and **Google Play Merchant Accounts** have strict country, banking, and sanctions restrictions:

- **AdMob:**
  - Not available in OFAC-sanctioned or restricted jurisdictions.
  - Even where AdMob accounts are allowed, **Myanmar (Burma)** developers frequently face **bank wire / SWIFT receiving limits**, intermediary bank rejection, or high wire fees, and some ad networks limit fill rates for Myanmar traffic.
  - Never misrepresent your country of residence or use someone else's unverified address — accounts failing PIN/ID/tax verification are permanently locked with frozen balances.
- **Google Play Merchant Account (Subscriptions / Paid Apps):**
  - **Not every country can register a Merchant account** to receive Play Billing payouts. As of recent Play Console lists, Myanmar is **not** universally supported for direct Google Play Merchant registration/payouts (check the current official *Supported locations for developer and merchant registration* help page in Play Console before planning revenue around Play Billing).
  - If your country is unsupported for direct Merchant payouts, common lawful options are:
    1. Rely on **AdMob + Rewarded Ads** where your account & bank are supported.
    2. Legally incorporate in a supported jurisdiction (e.g., Singapore / UK / US) with real tax/banking compliance — consult a qualified lawyer/accountant first.
    3. Use **Gora's built-in graceful fallback**: when Play Billing is unavailable on a device/region, the app never crashes and free users can still use the full VPN and rewarded unlocks.
