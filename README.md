# Hunch

**One random minute a day. Three Solana markets. Call them, seal the calls on Solana, and find out how honest your hunches are.**

Hunch is a native Android app (Kotlin, Jetpack Compose, Seeker Connect) for the Solana Seeker and any Android phone with a
Mobile Wallet Adapter wallet. Every day at a random minute, three markets open for three minutes:

- a **Solana major** (SOL, JUP, BONK, JTO, PYTH, RAY, WIF, cbBTC or SKR, the Seeker ecosystem token),
- a **long-tail token** picked from Coingecko's on-chain pool data, with its holder concentration, trust score and authorities,
- a **tokenized stock** traded on Solana (xStocks, Backpack and others), with the NYSE session right now.

You call each one higher or lower than its line for the next hour, and say how sure you are (50 to 95%). Your wallet seals
the three calls in a Solana memo transaction before anyone knows the result. An hour later the same pool's price settles
every card, and Hunch scores you with the Brier rule, the proper scoring rule that forecasters use: being right at 90% earns
the most, being wrong at 90% costs the most, and saying exactly how sure you are is the best strategy. Over time your
calibration chart shows whether your 70% calls come true 70% of the time.

That record is the point. The You tab opens with your last 30 days: how much more (or less) accurate your calls are than
a coin flip, your calibration by confidence band, and where your edge is (majors, long-tail tokens or tokenized stocks).
It is a short, honest feedback loop for anyone who trades on hunches, and it can be shared as a card.

Practice rounds run at any time (three fresh cards, three minutes to call, resolved in ten minutes), so there is always
something to play.

> APK: [hunch-1.0.1.apk](https://github.com/tradersirin-hash/hunch/releases/download/v1.0.1/hunch-1.0.1.apk)
> ([Releases](https://github.com/tradersirin-hash/hunch/releases)) · Demo video, 2:55 with captions and no audio:
> [YouTube](https://youtu.be/6WttltWgQX4) (opens on the countdown notification) · earlier cut as
> [hunch-demo.mp4](https://github.com/tradersirin-hash/hunch/releases/download/v1.0.0/hunch-demo.mp4)

| Round | Long-tail facts | Result | Calibration |
|---|---|---|---|
| ![Round](docs/screenshots/1-round.jpg) | ![Long-tail card](docs/screenshots/2-long-tail-facts.jpg) | ![Result notification](docs/screenshots/3-result-notification.jpg) | ![Calibration](docs/screenshots/4-calibration.jpg) |

<sub>Emulator with Fake Wallet, devnet seals, live Coingecko data.</sub>

## For judges

The track asks: *does it only make sense on a phone, and does the wallet flow work when a judge installs the APK?*

**It only makes sense on a phone.**
- The game is a moment, not a page. Once a day, at a random minute, a notification with a live countdown
  (`Reminders.kt`) gives every player the same three markets and three minutes, wherever they are.
- The calls are sealed by the wallet on the phone: one tap opens Seeker Connect, one approval signs (`Wallet.kt`,
  `HunchViewModel.seal`).
- The result comes back as a notification an hour later, with every call and its points.
- The home-screen widget keeps today's moment, your seal and your streak in view (`HunchWidget.kt`), and your round
  and your calibration card go out through the share sheet (`Share.kt`).

**The wallet flow works from a fresh install.**
1. Install the APK above and Fake Wallet (`fakewallet-v1-release.apk`, release v2.2.1 of
   solana-mobile/mobile-wallet-adapter) on an Android emulator or phone.
2. Open Hunch, allow notifications, tap **Connect with Seeker**, then **Authorize** in the wallet.
3. Tap **Start a practice round**, call the three cards, tap **Seal my 3 calls on Solana**, then **Authorize** and
   **Send transaction to cluster** in Fake Wallet. The result arrives ten minutes later.

- No SOL needed: on devnet Hunch pays the fee and the wallet only signs.
- No race against the clock: a Solana transaction expires about a minute after its blockhash. If that happens while
  the wallet screen is open, Hunch builds a fresh transaction and opens the wallet again by itself. While the wallet
  is open, a short foreground service ("Waiting for your wallet") stops Android from freezing Hunch in the background,
  so the wallet's answer always gets through (`WalletSessionService.kt`).
- A slow network does not strand you: reads are tried again after 2, 4 and 8 seconds before an error shows.
- Tested on 11 Dec 2026 on the Android emulator with this release APK, from a clean install each time (Hunch removed,
  Fake Wallet data cleared), driven by a script that pauses between taps:
  - on throttled 3G and EDGE networks, launch to a sealed call took 132 s and 103 s;
  - with the wallet's Send screen left open for 65 s, the transaction expired, Hunch asked again on its own, and the
    run ended in a sealed call;
  - left open for 100 s, the wallet adapter stops waiting (about 90 s): Hunch says nothing was sealed, and **Try again**
    starts a fresh seal while the round is open.

| Judging criterion | Where to see it |
|---|---|
| Usefulness | For anyone who trades on hunches: one honest number for how good their calls really are. The You tab shows skill against a coin flip (Brier), calibration by confidence band and the edge by market type. A new round every day and a streak bring you back next week. |
| Coingecko data at work | Eight endpoints build and settle every round ([table](#how-coingecko-api-is-used)): the long-tail pick comes from the pool megafilter, its risk facts from token info, and every line and every result from the same pool's OHLCV. |
| Execution | The release APK above; the judge path needs no SOL; expired transactions are rebuilt; reads retry on a slow network. `npm test` in `proxy/` runs the flow tests, `./gradlew testDebugUnitTest` in `android/` the scoring tests. |
| Solana integration | Seeker Connect (Mobile Wallet Adapter) connect and sign-and-send; a Memo seal checked on chain by signer, memo and block time; a Seeker Genesis Token lookup on mainnet; a verified dApp identity through Digital Asset Links ([details](#how-solana-is-used)). |
| Design and demo | The [demo video](https://youtu.be/6WttltWgQX4) opens on the three phone-only moments (the countdown notification, the one-tap seal in the wallet, the result notification), then follows one real daily round (9 Dec 2026): the countdown, the calls, the seal, the result notification and the record. |
| Bonus: Seeker features and dApp Store | [Seeker extras and dApp Store readiness](#seeker-extras-and-dapp-store-readiness) |

## Seeker extras and dApp Store readiness

**Seeker-specific features**
- **Seeker Genesis Token.** The proxy reads the player's Token-2022 accounts on mainnet and accepts a token whose mint
  belongs to the Seeker Genesis group (`SGT_GROUP` and `seekerGenesisMints` in `proxy/src/solana.js`). A holder gets the
  ◆ mark in the League, and one token counts once, so one Seeker is one seat.
- **SKR.** The Seeker ecosystem token rotates into the Solana-major card like SOL or JUP, with its own Solana pool,
  line, sparkline and Coingecko community sentiment (`MAJORS` in `proxy/src/rounds.js`).
- **Seeker Connect.** On a Seeker, Connect opens the device's certified wallet directly; on other phones, any Mobile
  Wallet Adapter wallet.

**Prepared for a Solana dApp Store listing**
- A release APK signed with Hunch's own key (it is not on Google Play): package `app.hunch`, versionCode 2,
  versionName 1.0.1, not debuggable, with `arm64-v8a` code. Certificate SHA-256
  `59:68:BC:4B:AE:FF:F6:74:FD:F2:52:65:E6:9D:DA:7D:9F:4E:7C:70:D5:0D:B6:B1:CD:1D:D6:F7:E8:05:76:35`, the same one the
  proxy's `/.well-known/assetlinks.json` names.
- Listing images in [`docs/dapp-store/`](docs/dapp-store/): icon 512×512 (opaque), banner 1200×600 and six 1080×1920
  screenshots.
- Public pages the store checks: the privacy policy at `/privacy` on the proxy, and the source and APK on GitHub.
- Not yet submitted. Still missing for the store: a terms of service page and a way for players to delete their data,
  which the store's publisher policy asks for. A store listing is made in the Solana Mobile Publisher Portal, under the
  publisher's own verified account and wallet.

## How Coingecko API is used

All market data comes from the Coingecko API (on-chain endpoints on the Analyst plan) through a small proxy that holds the
key. The app never sees the key.

| Feature in the app | Coingecko endpoint |
|---|---|
| Long-tail card: a liquid, busy, at least 3-day-old Solana pool listed on Coingecko, sorted by 1-hour trending | `GET /onchain/pools/megafilter` (`networks=solana`, `sort=h1_trending`, reserve, volume, age and tx-count minimums, `checks=on_coingecko`); falls back to `GET /onchain/networks/solana/trending_pools` |
| Long-tail facts: holders, top-10 share, GT score, mint and freeze authority, honeypot flag | `GET /onchain/networks/solana/tokens/{address}/info` |
| Major card: the token's most liquid pool against SOL, USDC or USDT | `GET /onchain/networks/solana/tokens/{address}/pools` |
| Every card's line and 3-hour sparkline (5-minute candles of that pool) | `GET /onchain/networks/solana/pools/{pool}/ohlcv/minute?aggregate=5` |
| Settlement: the 1-minute close of the same pool at the resolve time | `GET /onchain/networks/solana/pools/{pool}/ohlcv/minute?aggregate=1&before_timestamp=…` |
| Live price against the line while a round runs; stock card liquidity and volume | `GET /onchain/networks/solana/pools/multi/{pools}` |
| Community sentiment on the major card | `GET /coins/{id}` (`sentiment_votes_up_percentage`) |
| "Your on-chain trading, for contrast": realized and unrealized PnL of the connected wallet | `GET /onchain/wallets/{address}/pnl?networks=solana` |

The line and the result come from the same pool and the same source, so they are always comparable. A card with no trade
or no move at the resolve minute is void and does not count. Responses are cached at the edge (30 to 60 seconds) so one
round costs a handful of calls however many people play.

Attribution "Powered by Coingecko API" (linked to coingecko.com/en/api) sits next to the data on every screen, the widget
and the share card.

## How Solana is used

- **Seeker Connect** (`com.solanamobile:seeker-connect` 0.2.0, on Mobile Wallet Adapter): connect, and sign-and-send of the
  seal transaction. On a Seeker it opens the certified wallet directly; elsewhere any MWA wallet (tested with Fake Wallet).
- **Verified dApp identity**: the app's MWA identity URI is the proxy's domain, which serves
  `/.well-known/assetlinks.json` with the release certificate. The wallet checks it and shows "Verification successful",
  so a look-alike app cannot claim to be Hunch. The seal transaction is built inside the wallet session, so its
  blockhash is as fresh as possible when the wallet signs.
- **The seal**: one legacy transaction with one Memo program instruction, `hunch:1:<roundId>:<calls>` (for example
  `hunch:1:d-2026-12-14:U70,D60,U55`), signed by the player's wallet. The proxy reads the transaction back over RPC and
  accepts it only if the player's key signed it, the memo matches the calls, and its block time falls inside the round's
  window. Nobody, including Hunch, can change a call after the fact.
- **Free on devnet**: the proxy builds the transaction with its own devnet key as fee payer and signs first; the player's
  wallet adds its signature and sends it. A judge with an empty wallet finishes the whole flow. On mainnet (a setting) the
  player's wallet pays the fee.
- **Seeker Genesis Token**: the proxy looks for a Token-2022 account of the player holding one token whose mint is a member
  of the Seeker Genesis group (`GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te`), on mainnet, and marks the player in the
  league. One token counts once.
- **A real seal** from the emulator test with Fake Wallet, sponsored fee payer plus the player's signature:
  [`5MxJfm…hEDCSd`](https://explorer.solana.com/tx/5MxJfmAG9vdVpNR6AHbbKU8LX85xJ61UVD8vJWMWXZGkzRy5QqhATA2y4DzuaDeG8nzkh6eju5MBCNY6YjhEDCSd?cluster=devnet)
  with the memo `hunch:1:p-mxf8vy95-o8qs:U65,U65,U65`.

## Scoring

For a call with confidence `p` in the chosen direction, the Brier score is `(1 − p)²` when right and `p²` when wrong.
Points are `100 × (1 − 4 × Brier)`: a 50% call is always 0, a 70% call is +64 or −96, a 95% call is +99 or −261.
Skill is `1 − mean Brier ÷ 0.25`: 0 is a coin flip, anything above beats it. The league counts daily rounds only.

## Architecture

```
Android app (Kotlin, Compose, Seeker Connect)
   │  HTTPS, no keys
   ▼
Hunch proxy (Cloudflare Worker + D1, cron every minute)
   ├── Coingecko API (key as a Worker secret)
   └── Solana RPC (devnet and mainnet): blockhash, transaction checks, Seeker Genesis lookup
```

- `android/`: the app. Screens: Today, the round, League, You (calibration chart, edge by market type, recent rounds,
  wallet PnL, settings). Reminders use AlarmManager; the widget uses RemoteViews; the share card is drawn on a Canvas.
- `proxy/`: the Worker. `src/rounds.js` builds the cards, `src/solana.js` builds and checks the memo transaction,
  `src/score.js` scores. `npm test` runs the flow tests against a fake Coingecko and a fake RPC.

## Setup

Requirements: Android Studio (or JDK 21 and the Android SDK, platform 37), Node.js 22, and for deployment a Cloudflare
account with `wrangler`.

1. Copy `.env.example` to `.env` and fill it in.
2. Proxy, local run:
   ```
   cd proxy
   npm run keygen      # devnet sponsor key into proxy/.secrets (fund it at faucet.solana.com)
   npm test
   npm run dev         # http://localhost:8787
   ```
3. Android:
   ```
   cd android
   ./gradlew assembleDebug        # uses HUNCH_PROXY_URL from ../.env (emulator to local proxy: http://10.0.2.2:8787)
   ```
4. On the emulator install a Mobile Wallet Adapter wallet (for example Fake Wallet from
   solana-mobile/mobile-wallet-adapter), then open Hunch, connect, and play a practice round. Fake Wallet signs and
   sends on two screens: **Authorize**, then **Send transaction to cluster**. Hunch builds the transaction after you
   authorize, so only the Send screen is timed: a Solana transaction expires about a minute after its blockhash. If it
   expires first, Hunch builds a fresh one and opens the wallet again.
5. Deploy the proxy:
   ```
   cd proxy
   npx --no-install wrangler d1 create hunch          # put the id into wrangler.toml
   npx --no-install wrangler d1 execute hunch --remote --file schema.sql
   npx --no-install wrangler secret put COINGECKO_API_KEY
   npx --no-install wrangler secret put SPONSOR_DEVNET_SECRET
   npx --no-install wrangler secret put HUNCH_SALT
   npx --no-install wrangler deploy
   ```
6. Release APK:
   ```
   cd android
   node make-release-key.mjs      # once: .secrets/hunch-release.jks and keystore.properties (both gitignored)
   ./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk
   ```
   The script prints the certificate's SHA-256; put it into `ANDROID_CERT_SHA256` so the proxy serves a matching
   `/.well-known/assetlinks.json`.

## Built on

- Template: `kotlin-compose-minimal` from solana-mobile/templates (commit `44efac78`), created with
  `npx solana-mobile create` (solana-mobile 0.6.0). The first commit of this repository is the untouched template.
- Reused from Weekend Gap (github.com/tradersirin-hash/weekend-gap, same author, MIT), our Analytics-track entry: the NYSE
  calendar (`proxy/src/calendar.js`, cut down) and the list of tokenized stocks with liquid Solana pools and their weekend
  record (`proxy/src/stocks.js`, generated from Weekend Gap's report). Everything else is new: the game, the rounds, the
  seal, the scoring, the proxy and the app.

## Privacy

Hunch stores your wallet address, your sealed calls and their scores. No email, no name, no tracking. The policy is served at
`/privacy` on the proxy.

## License

Apache-2.0, the same as the solana-mobile template this app starts from.
