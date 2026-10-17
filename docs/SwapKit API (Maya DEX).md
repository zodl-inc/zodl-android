# SwapKit API (Maya DEX) — integration reference

> **Status: implemented (MOB-1396).** This document describes the **external SwapKit API** the app uses for
> its SwapKit-routed swap providers, Maya Protocol (Maya DEX), and Flashnet (§11a), configured but switched off while its shielded flow is unconfirmed. The internal build spec is
> [SwapKit Spec (Maya DEX).md](SwapKit%20Spec%20%28Maya%20DEX%29.md).
>
> Everything below is sourced from SwapKit's public docs **and verified against the live production API**
> (`/tokens`, `/price`, `/v3/quote`, `/v3/swap`, `/track`, the last verification on 2026-10-17 with
> `disableBuildTx`, so no funds moved). Cross-check the OpenAPI (`https://api.swapkit.dev/docs/json`) if
> shapes change.

> **✅ Live-verified facts the integration relies on.**
> - **Quote/route provider id is `MAYACHAIN_STREAMING`, not `MAYACHAIN`.** `MAYACHAIN` is only the
>   `/tokens?provider=` namespace; `providers:["MAYACHAIN"]` on `/v3/quote` returns `noRoutesFound`.
> - **Maya is live for shielded ZEC, selling ZEC only.** With `sourceAddress` = the wallet's unified `u1…`
>   address, `/v3/swap` returns `inboundAddress` (Maya's transparent vault), a `shieldedMemo` with Maya's own
>   unified address and `txHint: "transferWithMemo"`: the deposit is **one transaction with two outputs**, the
>   value to the vault without a memo and a **zero-valued shielded note to that unified address carrying the swap
>   memo** (§7, per SwapKit's
>   [Zcash shielded and unified addresses guide](https://docs.swapkit.dev/guides/chain-specific-guides/zcash-shielded-and-unified-addresses)).
>   The wallet does not use Maya to buy ZEC.
> - **The memo puts the wallet's unified address in as the refund address** (§7), so refunds go back to the
>   shielded wallet.
> - **`inboundAddress` (also echoed as `targetAddress`) is Maya's shared transparent vault, and the deposit's
>   value must go there.** Maya skips a shielded transaction without a nonzero transparent output to its vault:
>   a single shielded send to the unified address, the shape the app built until 2026-10-17, was ignored on
>   mainnet. The memo note never carries value.
> - **`/track` is keyed by `{hash, chainId: "zcash"}`** of the deposit transaction; `{depositAddress}` answers
>   `404 depositChannelNotFound` because the vault is shared (§8).
> - **No price on `/tokens`**; quote `meta.assets[].price` carries quote-time USD, `POST /price` the list prices.
> - **Production key required.** The dashboard **"Is Production"** flag must be on — a non-production key
>   quotes fine but `/v3/swap` rejects every build with `sellAssetAmountTooSmall` (§3).
> - **`expiration`** on the route and on `/v3/swap` is unix seconds, about 75 minutes after the quote.

---

## 1. What SwapKit is and why we want it

SwapKit (by the THORSwap team) is a cross-chain swap **aggregator API**. A single `/v3/quote`
call fans out across multiple liquidity providers — THORChain, **Maya Protocol (Maya DEX)**,
Chainflip, NEAR Intents, and single-chain DEX aggregators (1inch, Jupiter) — and returns one or
more ranked routes. For MOB-1396 we care specifically about **Maya Protocol**, which supports
native **Zcash (ZEC)** swaps and often gives a better/al­ternate rate than NEAR Intents.

The aggregator behaviour MOB-1396 asks for (fire both providers in parallel, default-select the
higher "You get" amount, let the user override) maps cleanly onto: keep calling NEAR 1Click as
one quote source, add SwapKit as a second one, and compare the receive amounts. One SwapKit `/v3/quote`
naming several providers returns one route per provider that can route the pair, so the SwapKit source quotes
Maya (and any further SwapKit-routed provider) with a single call — one per pair of identifiers when providers
list a token under different contracts.

## 2. Base URL, environments, docs

| | |
|---|---|
| **Production base URL** | `https://api.swapkit.dev` |
| Interactive docs | `https://api.swapkit.dev/docs/` |
| OpenAPI JSON (authoritative schema) | `https://api.swapkit.dev/docs/json` |
| Human docs | `https://docs.swapkit.dev/` |
| Full docs export (LLM-readable) | `https://docs.swapkit.dev/llms-full.txt` |
| API-key / partner dashboard | `https://dashboard.swapkit.dev/` |
| Swap explorer (track UI) | `https://track.swapkit.dev/` |

> ⚠️ Ignore the older `api.thorswap.net` / `dev-api.thorswap.net` docs (the
> `swapkit/SwapKit` GitHub `docs` branch) — they're explicitly marked outdated. Use
> `api.swapkit.dev` and `docs.swapkit.dev`.

## 3. Authentication

All requests authenticate with an API key in a request header:

```
x-api-key: <YOUR_API_KEY>
Content-Type: application/json
```

- Register for a key in the dashboard (`https://dashboard.swapkit.dev/`).
- Sending `x-api-key` **automatically applies the affiliate addresses and fee values**
  configured for your partner account in the dashboard — i.e. our revenue split can be
  configured server-side rather than per request (compare with the NEAR 1Click flow, which
  passes the affiliate address/bps explicitly in the quote request).
- An optional `Referer: <project-name>` header is also accepted for attribution.
- **The key must be flagged "Is Production" in the dashboard.** Verified the hard way: a
  non-production key authenticates and **quotes** fine, but every `/v3/swap` build is rejected with
  `sellAssetAmountTooSmall` (an unrelated-looking, uninterpolated error). Once the key was flipped to
  production, builds returned `targetAddress` + `memo` normally.

> **Secret handling:** the key follows the same convention as the NEAR 1Click bearer token, which is
> embedded directly in `NearApiProvider.kt` — the SwapKit key is **hardcoded** in `KtorSwapkitApiProvider`
> and sent via the `x-api-key` header. The shared `HttpClientProvider` redacts `x-api-key` from logs, like
> `Authorization`. Rotation is handled with SwapKit through the dashboard.

## 4. Asset nomenclature

Assets are identified as **`CHAIN.TICKER`**, or **`CHAIN.TICKER-CONTRACTADDRESS`** for tokens:

| Example | Meaning |
|---|---|
| `BTC.BTC` | Native bitcoin |
| `ETH.ETH` | Native ether |
| `ETH.USDC-0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48` | USDC on Ethereum |
| `ZEC.ZEC` | Native Zcash (Maya-supported) |

Always resolve the exact asset string from **`/tokens?provider=MAYACHAIN`** rather than hardcoding.
(Verified: Maya's ZEC is `ZEC.ZEC`, `decimals: 8`, chainId `zcash`. The `/swapTo`/`/swapFrom`
endpoints also list identifiers but are aggregator-wide and **cannot** be scoped to Maya — see §5/§12.)

## 5. Endpoints overview

| Order | Method | Path | Purpose |
|---|---|---|---|
| 1 | `GET` | `/providers` | List available providers and the chains each supports |
| 2 | `GET` | `/tokens` | List supported tokens (optionally per provider) |
| — | `POST` | `/price` | Batch USD prices by asset identifier (the token list has **no** price — see §12) |
| 3 | `POST` | `/v3/quote` | **Price discovery** — ranked routes, amounts, fees, ETA (no tx) |
| — | `GET` | `/swapTo` | Given `?sellAsset=`, the assets you can swap **to** — aggregator-wide, **not** Maya-scopable (§12) |
| — | `GET` | `/swapFrom` | Given `?buyAsset=`, the assets you can swap **from** — aggregator-wide, **not** Maya-scopable (§12) |
| 4 | `POST` | `/v3/swap` | **Execution build** — turn a chosen `routeId` into a broadcastable tx |
| 5 | `POST` | `/track` | Track a swap's status to completion |

Typical lifecycle: `/providers` + `/tokens` + `/price` (cache) → `/v3/quote` (per user input) →
`/v3/swap` (on confirm) → sign & broadcast client-side → `/track` (poll until terminal).

## 6. `/v3/quote` — request a quote

`POST https://api.swapkit.dev/v3/quote`

### Request body

| Field | Type | Req | Description |
|---|---|---|---|
| `sellAsset` | string | ✅ | Asset being sold, `CHAIN.TICKER` (e.g. `ZEC.ZEC`) |
| `buyAsset` | string | ✅ | Asset being bought |
| `sellAmount` | string | ✅ | Amount in **decimal units**, dot-separated (e.g. `"0.1"`) — note: decimal, not base units |
| `slippage` | number | ❌ | Max slippage in **percent** (`5` = 5%). This is the "Price flexibility" value |
| `providers` | string[] | ❌ | Restrict routing to specific providers (e.g. `["MAYACHAIN_STREAMING"]`). Omit to search all routes |
| `sourceAddress` | string | ⚠️ | Sender address. Optional for **price-only** discovery, but **required if you intend to `/v3/swap` the route** — see the ⚠️ note below |
| `destinationAddress` | string | ⚠️ | Recipient address. Same as above — must be set at quote time for the route to be buildable |

> **⚠️ Verified (2026-06-29, live): addresses bind to the route at _quote_ time.** A quote requested without
> `sourceAddress`/`destinationAddress` produces a route whose addresses are placeholders (`"{sourceAddress}"`),
> and `/v3/swap` then rejects it with **`500 invalidRoute`** ("Must have source and destination addresses, and
> they cannot be dummy addresses or like `{destinationAddress}`, `{sourceAddress}`"). So
> `SwapkitSwapDataSource.requestQuotes` sends `sourceAddress` (the wallet's unified address, which becomes the
> refund address) and `destinationAddress` on the **`/v3/quote`** call, not only on `/v3/swap`.
>
> **⚠️ Verified (live):** `invalidRoute` *also* fires for **dummy** destination addresses — the bitcoinjs
> example `bc1qar0srrr…` is rejected. Any real address works (the live tests use the genesis address
> `1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa`).
| `affiliateFee` | number | ❌ | Per-request override in **bps** (0–1000). **Zodl does not send this** — the rate is set in the dashboard (console) and read back from the response `meta.affiliateFee` |
| `cfBoost` | boolean | ❌ | Enable Chainflip "boost" for better rates (Chainflip routes only) |
| `maxExecutionTime` | number | ❌ | Cap on acceptable execution time, seconds |

> **Exact-input only (confirmed) — Maya can't do `EXACT_OUTPUT`.** `/v3/quote` takes a fixed
> `sellAmount` and returns an estimated `expectedBuyAmount`; there is **no** `buyAmount`/`targetAmount`/
> `exactOut` parameter and no swap-type flag. Maya is deposit-to-vault (send input, receive market output
> bounded by the memo limit), so exact-output cannot exist. The aggregator therefore quotes Pay
> (`EXACT_OUTPUT`) and swaps into ZEC (`FLEX_INPUT`) with NEAR alone; Maya competes on swaps from ZEC
> (`EXACT_INPUT`).

### Response

| Field | Type | Description |
|---|---|---|
| `quoteId` | string | UUID for this quote response |
| `routes` | QuoteRoute[] | Ranked available routes (see below) |
| `providerErrors` | QuoteError[]? | Per-provider errors (e.g. one provider failed while another succeeded) |
| `error` | string? | Root-level error for a bad request (e.g. `noRoutesFound`) |

**QuoteRoute:**

| Field | Type | Description |
|---|---|---|
| `routeId` | string | UUID of this specific route — pass to `/v3/swap`. **Valid ~75 min** (live-verified; see `expiration`), then re-quote |
| `providers` | string[] | Providers used by this route (e.g. `["MAYACHAIN_STREAMING"]`, `["THORCHAIN"]`, `["NEAR"]`) |
| `sellAsset` / `buyAsset` | string | Echo of the pair |
| `sellAmount` | string | Sell amount |
| `expectedBuyAmount` | string | **The "You get" amount** — estimated received amount of `buyAsset` |
| `expectedBuyAmountMaxSlippage` | string | Worst-case received amount at max slippage (the guaranteed minimum) |
| `fees` | Fee[] | Fee breakdown — see §9 |
| `estimatedTime` | object | `{ inbound, swap, outbound, total }` in seconds |
| `expiration` | string | Absolute **unix-seconds** TTL of this route/`routeId` — **~75 min out** (live-verified 2026-06-30); re-quote once past it |
| `totalSlippageBps` | number | Expected total slippage / price impact (bps; **negative = cost**, e.g. `-70.38`) |
| `legs` | Leg[] | Individual hops of a multi-step route — see §10 (single leg for Maya ZEC↔token) |
| `warnings` | array | Provider warnings to surface to the user (empty `[]` on the clean Maya quotes observed) |
| `meta` | object | `assets[]` (`asset`/`price`/`image`), `tags[]`, `streamingInterval`, `maxStreamingQuantity`, `priceImpact`, `affiliate`, `affiliateFee`, `isFastQuote`, `isRefreshed` |
| `meta.tags` | string[] | Any of `"FASTEST"`, `"RECOMMENDED"`, `"CHEAPEST"` — SwapKit's own ranking |
| `nextActions` | object | Hints about the next request to make in the flow |

**Aggregator selection note (MOB-1396):** the app's rule is "default-select the higher *You get*
amount after fees". Use `route.expectedBuyAmount` for that comparison against the NEAR quote's
`amountOutFormatted`. SwapKit's `meta.tags` (`RECOMMENDED`/`CHEAPEST`) is SwapKit's *internal*
cross-route ranking and is **not** the same thing as our provider comparison — don't conflate
them. The app passes the `quoteProviders` of every SwapKit-routed provider (today `["MAYACHAIN_STREAMING"]`)
and gets at most one route per provider to compare; providers whose catalogs name the buy token by different
identifiers (contracts) are asked by one `/v3/quote` per identifier pair. Verified live: one `/v3/quote` with
`providers: ["MAYACHAIN_STREAMING", "FLASHNET"]` returns one route per provider (`route.providers` names it); a
provider that cannot route the pair (e.g. Flashnet with a `u1` source) is simply absent from `routes`, with no
error.

### Example request

```bash
curl -X POST "https://api.swapkit.dev/v3/quote" \
  -H "Content-Type: application/json" \
  -H "x-api-key: YOUR_API_KEY" \
  -d '{
    "sellAsset": "ZEC.ZEC",
    "buyAsset": "ETH.USDC-0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48",
    "sellAmount": "1.0",
    "slippage": 2,
    "providers": ["MAYACHAIN_STREAMING"]
  }'
```

### Example response (abridged)

```json
{
  "quoteId": "…",
  "routes": [
    {
      "routeId": "eed91159-86bd-4674-9558-48f7e4f8bac0",
      "providers": ["MAYACHAIN_STREAMING"],
      "sellAsset": "ZEC.ZEC",
      "buyAsset": "ETH.USDC-0xa0b8…eb48",
      "sellAmount": "1.0",
      "expectedBuyAmount": "99.01",
      "expectedBuyAmountMaxSlippage": "97.03",
      "totalSlippageBps": 20,
      "fees": [ /* see §9 */ ],
      "estimatedTime": { "inbound": 30, "swap": 6, "outbound": 624, "total": 660 },
      "meta": {
        "assets": [
          { "asset": "ZEC.ZEC", "price": 35.1, "image": "https://…/zec.zec.png" }
        ],
        "tags": ["RECOMMENDED"]
      }
    }
  ]
}
```

## 7. `/v3/swap` — build the deposit

`POST https://api.swapkit.dev/v3/swap`

Takes a `routeId` from `/v3/quote` and returns the deposit target and memo, and — unless disabled — a
ready-to-sign transaction. **Zodl sets `disableBuildTx:true` + `disableBalanceCheck:true`**: SwapKit cannot
build from shielded notes, so the app builds and signs the ZEC deposit itself through the Zcash SDK.

### Request body

| Field | Type | Req | Description |
|---|---|---|---|
| `routeId` | string | ✅ | The chosen route's id (valid about 75 min after quoting) |
| `sourceAddress` | string | ✅ | The wallet's unified `u1…` address — also the refund address the memo carries |
| `destinationAddress` | string | ✅ | Recipient address of the bought asset (real, non-dummy) |
| `disableBuildTx` | boolean | — | **`true` for Zodl** — skip building the chain tx (`tx` comes back `null`) |
| `disableBalanceCheck` | boolean | — | **`true` for Zodl** — skip the on-chain balance check (the SDK send enforces it) |

### Response (verified, shielded `u1…` source)

| Field | Type | Description |
|---|---|---|
| `swapId` | string | Id of the swap; kept for tracking and support |
| `routeId`, `quoteCreatedAt`, `createdAt` | | Echo of the route and timestamps |
| `inboundAddress` | string | Maya's **shared transparent vault** (`t1…`/`t3…`): the deposit's value, `sellAmount` in zatoshi, is paid here without a memo. Required: no quote is offered without it |
| `targetAddress` | string | The same vault, echoed; never read as a fallback for `inboundAddress` |
| `shieldedMemo` | object | **`unifiedAddress`** — Maya's unified address (178 chars, Orchard + Sapling receivers), the target of the zero-valued memo note; `uivk` — its incoming viewing key |
| `memo` | string | **The swap instruction**, carried by the zero-valued memo note (about 238–246 bytes) |
| `txHint` | string | `"transferWithMemo"` — a transfer to the vault plus a memo note |
| `expiration` | number | Unix seconds after which the deposit is no longer honoured (about 75 min out) |
| `sellAmount`, `expectedBuyAmount`, `expectedBuyAmountMaxSlippage`, `totalSlippageBps`, `fees`, `legs`, `meta`, `providers`, `warnings`, `estimatedTime` | | Carried over from the quote for final confirmation |

With a transparent `t1…` source there is **no** `shieldedMemo`; the app always quotes with a unified address.
For a unified source the response carries **no `tx`**.

Live response, 2026-10-17 (`ZEC.ZEC` → `ETH.USDC`, `sellAmount` 0.002, `u1…` source, `disableBuildTx`):

```json
{
  "swapId": "5fe79526-6956-4a51-929b-21f7b0088e0d",
  "inboundAddress": "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r",
  "targetAddress": "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r",
  "shieldedMemo": { "unifiedAddress": "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vnr90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582", "uivk": "uivk14t7z…" },
  "memo": "=:ETH.USDC:0x5290…9EE7/<wallet u1…>:213858300/3/0:_/nc:15/0",
  "txHint": "transferWithMemo",
  "sellAmount": "0.002",
  "expiration": "1792266940"
}
```

Common errors: `insufficientBalance`, `unableToBuildTransaction`, `invalidRoute` (dummy/placeholder
addresses), `invalidSourceAddress` / `invalidDestinationAddress`, plus quote expiry (re-quote after about
75 min).

### Memo grammar

```
=:<assetAbbrev>:<destination>/<refundUA>:<minOut>/<interval>/<quantity>:_/<affiliate>:<bps>/0
e.g. =:b:<btc-destination>/<wallet u1…>:714956/3/0:_/nc:15/0
```

- `assetAbbrev` — the buy asset: a short code (`b` = `BTC.BTC`), the full identifier, the identifier with
  the token contract shortened to a suffix, or the bare `CHAIN.TICKER` of a token (`ETH.USDC`), the form live
  memos use.
- `destination` / `refundUA` — the recipient of the bought asset, and the wallet's unified address for refunds.
- `minOut` — the swap limit in **1e8 base units** whatever the asset's decimals; it must be at least
  `expectedBuyAmountMaxSlippage`.

The memo alone instructs Maya, so the app checks every one of these fields against the request before it
offers the quote (spec §3, memo guard), and rejects a memo that is blank or longer than the 512-byte shielded
memo.

### Signing the deposit

One transaction with two outputs, proposed from a two-payment ZIP-321 request (`SwapMemoNoteDepositRequest`,
built with the ZIP-321 library) through `proposeFulfillingPaymentUri`, by the Zashi, Keystone (PCZT) or Ledger
pipeline:

```
zcash:?address.1=<inboundAddress>&amount.1=<sellAmount>&address.2=<shieldedMemo.unifiedAddress>&amount.2=0&memo.2=<base64url(memo)>
```

1. **Value** — the exact `sellAmount` to `inboundAddress`, without a memo (a transparent output cannot carry one).
2. **Memo note** — zero ZEC to `shieldedMemo.unifiedAddress`, carrying `memo`. librustzcash allows a
   zero-valued payment to a shielded recipient; only a zero-valued transparent output is rejected.

Before signing and again before broadcast the app checks that the proposal is exactly these two payments of
the selected quote (`pays`). A printable-ASCII memo needs Ledger Zcash app 3.9.2 or later.

Open questions:

- **Ironwood.** Since NU6.3 librustzcash builds every payment to an Orchard receiver in the Ironwood bundle
  (the Orchard turnstile of `zcash_client_backend` input selection), so the memo note is an Ironwood output,
  not an Orchard one. Whether Maya reads the memo of an Ironwood output is still to be confirmed with
  SwapKit/Maya; the app does not work around it.
- **Hardware signers.** Whether Keystone and the Ledger Zcash app sign a transaction with a transparent output
  plus a zero-valued shielded memo output is not yet verified on a device.

### Example request

```bash
curl -X POST "https://api.swapkit.dev/v3/swap" \
  -H "Content-Type: application/json" \
  -H "x-api-key: YOUR_API_KEY" \
  -d '{
    "routeId": "eed91159-86bd-4674-9558-48f7e4f8bac0",
    "sourceAddress": "<wallet-u1-address>",
    "destinationAddress": "<recipient-address>",
    "disableBuildTx": true,
    "disableBalanceCheck": true
  }'
```

### Constructing the app's `SwapQuote`

Built in `SwapkitSwapDataSource.requestQuotes` from `/v3/quote` + `/v3/swap` + request inputs, one per
provider whose route the `/v3/quote` returned.

| `SwapQuote` field | Source for Maya |
|---|---|
| `originAsset` / `destinationAsset` | ✅ request (ZEC + the selected asset) |
| `depositAddress` | ✅ `/v3/swap` `inboundAddress`, validated as a plain Transparent address (the value output) |
| `depositMemoAddress` | ✅ `/v3/swap` `shieldedMemo.unifiedAddress`, validated as a Unified address (the memo note) |
| `depositMemo` | ✅ `/v3/swap` `memo` |
| `swapId` | ✅ `/v3/swap` `swapId` |
| `destinationAddress` / `refundAddress` | ✅ request inputs, checked against the memo |
| `provider` | ✅ `SwapProvider.MAYA` |
| `slippage` | ✅ request input (percent) |
| `amountInFormatted` / `amountOutFormatted` | ✅ `sellAmount` / `expectedBuyAmount` |
| `mode` | 🟡 constant `EXACT_INPUT` |
| `amountIn` / `amountOut` | 🟡 formatted × 10^decimals |
| `amountInUsd` / `amountOutUsd` / `zecExchangeRate` | 🟡 from `meta.assets[].price` |
| fees | 🟡 every `fees[]` entry priced in USD; `affiliate` entries reported apart (§9) |
| `timestamp` | 🟡 local `now()` at quote time |
| `deadline` | ✅ `/v3/swap` `expiration` (75 min fallback only if absent) |

## 8. `/track` — swap status

`POST https://api.swapkit.dev/track`

### Request body

| Field | Type | Description |
|---|---|---|
| `hash` | string | Id of the deposit transaction |
| `chainId` | string | `"zcash"` for a ZEC deposit (the Maya token list uses chain id `zcash` for ZEC) |

`{depositAddress}` is a NEAR Intents lookup; for Maya's shared vault it answers `404 depositChannelNotFound`.
An unknown `hash` answers `txNotFound`, which the app reads like a deposit-only answer (below): `PENDING`, then
`EXPIRED` once the saved deadline plus the one-hour grace has passed, and logs as a warning with the hash and the
chain id. A swap saved as `SUCCESS`, `REFUNDED` or `FAILED` keeps its saved status on such an answer (below).
Every other error is surfaced. The app sends the SDK's `txIdString()` (display byte order, as explorers show it),
and `/track` resolves it: on 2026-10-15 the id `txIdString()` produced for a mined Maya deposit, `9ff08d0a…448cc`
(redacted here), answered the deposit-only response below (block 3518578, `type` `native_send`).
`KtorSwapkitApiProviderLiveTest` tracks such an id, read from the `ZCASH_LIVE_MAYA_DEPOSIT_TX_ID` env var, when
the live tests are enabled.

### Response (verified — real Maya swaps)

Top-level: `chainId`, `hash`, `block`, `type` (`"swap"`, `"native_send"`, …), `status`,
`trackingStatus`, `fromAsset`/`fromAmount`/`fromAddress`, `toAsset`/`toAmount`/`toAddress`,
`finalisedAt`, `meta`, `payload`, `legs[]`.

- **`fromAmount`/`toAmount` are the *realized* on-chain amounts** (the actual deposited / received).
- **`meta` is minimal** — only `{ provider, providerAction, images }`. **No** USD/price, **no** slippage,
  **no** quote echo.
- **`payload.memo`** echoes the executed memo.
- **`finalisedAt`** is `-1` at the top level until the swap finalises; `legs[].finalisedAt` carry real unix
  timestamps once each hop confirms.

```json
{
  "chainId": "zcash", "hash": "dfa2039a…", "block": 3394634,
  "type": "swap", "status": "completed", "trackingStatus": "completed",
  "fromAsset": "ZEC.ZEC", "fromAmount": "0.1297", "fromAddress": "t1YgD…",
  "toAsset": "ETH.ETH",   "toAmount": "0.03064351", "toAddress": "0xDf1e…",
  "finalisedAt": -1,
  "meta": { "provider": "MAYACHAIN_STREAMING", "providerAction": "swap", "images": {…} },
  "payload": { "memo": "=:e:0xdf1ed…:2911663/1/0:dx:0" },
  "legs": [ { "type": "native_send", "status": "completed", "finalisedAt": 1782722314, … } ]
}
```

### Deposit-only response (observed 2026-10-15 — real Maya deposit)

Minutes after a Maya deposit is broadcast, before Maya has observed the inbound, `/track` answers with the
deposit transaction alone. `type` is `native_send`, both sides are the sell asset with `-1` amounts and blank
addresses, and `status`/`trackingStatus` are those of the ZEC send (`completed` once it is mined) — they say
nothing about the swap:

```json
{
  "chainId": "zcash", "hash": "9ff08d0a…448cc", "block": 3518578,
  "type": "native_send", "status": "completed", "trackingStatus": "completed",
  "fromAsset": "ZEC.ZEC", "fromAmount": "-1", "fromAddress": "",
  "toAsset": "ZEC.ZEC",   "toAmount": "-1",   "toAddress": "",
  "finalisedAt": 1792062897, "meta": {…}, "payload": { "memo": "" },
  "legs": [ { …the same, "type": "native_send" } ]
}
```

The app tells such an answer apart from one describing the swap (`describedSwap` in `SwapkitTrackedSwap.kt`):

- **Describes the swap** — the last leg whose `toAsset` is the destination asset, or a top level of `type`
  `swap` (or no `type`) whose `toAsset` is the destination asset; a top-level `swap` that is `refunded` counts
  whatever asset the refund is paid in. Its `status` (else `trackingStatus`) is mapped with the table below; the
  leg's `toAmount`/`toAddress` win over the top level's.
- **Describes only the deposit** — anything else: `native_send`, an unknown `type`, a `toAsset` that is the sell
  asset or blank, an empty body. The swap stays `PENDING` (or `EXPIRED` once the saved deadline plus the one-hour
  grace has passed), its `status` is ignored, and the status is built from the saved metadata alone. It is never
  `SUCCESS` or `FAILED`, and never a destination-asset mismatch.
- **A saved outcome is kept** — a swap saved as `SUCCESS`, `REFUNDED` or `FAILED` keeps that status with its saved
  assets and amounts on every answer without an outcome: a deposit-only answer, `txNotFound`, or a swap-describing
  answer still `pending` or `swapping`. An answer reporting an outcome is used as above.
- Non-positive amounts (`-1`, `0`) and blank addresses are treated as missing, so the saved values stay.
- `type`, `status` and `trackingStatus` decode leniently to the enums `SwapkitTrackType` (`swap`, `native_send`)
  and `SwapkitTrackStatus` (the values below), ignoring case: a value the app does not know decodes to `UNKNOWN`
  and a missing, null or blank one to null, never failing the response. An `UNKNOWN` type describes only the
  deposit; an `UNKNOWN` or missing status of a swap-describing answer is `PENDING`.

### `status` values

| Value | Meaning | App `SwapStatus` |
|---|---|---|
| `not_started` | Pending initiation | `PENDING` |
| `pending` | Detected in mempool, awaiting confirmation | `PENDING` |
| `swapping` | Swap in progress | `PROCESSING` |
| `completed` | Finished successfully | `SUCCESS` |
| `refunded` | Reverted (e.g. slippage constraints) — funds returned | `REFUNDED` |
| `failed` | Failed | `FAILED` |
| `unknown` | Other | `PENDING` |

### Deposit submission & post-broadcast model

Unlike NEAR 1Click, **SwapKit/Maya has no deposit-submit step.** Maya watches its address: once the deposit
with its memo lands, it is detected on-chain automatically, and `/track` only reads existing state.

| Step | NEAR 1Click | Maya / SwapKit |
|---|---|---|
| After broadcasting the deposit | `POST /v0/deposit/submit {txHash, depositAddress}` | **nothing** — detected on-chain |
| Swap record key | per-swap deposit address | deposit transaction id (the address is shared) |
| Status lookup | `GET /v0/status?depositAddress=…` | `POST /track {hash, chainId: "zcash"}` |

### Reconstructing the app's `SwapQuoteStatus`

`/track` echoes neither the quote nor any USD or slippage figure, so the swap metadata saved when the deposit
is sent carries what it cannot: `depositTxId`, `chainId`, `swapId`, `slippage`, `deadline`, the affiliate
fee, the amount sent, the destination and refund addresses and the quote-time USD values (spec §7).

| `SwapQuoteStatus` field | Source for Maya |
|---|---|
| `originAsset` / `destinationAsset` | 💾 saved `origin`/`destination`; a swap-describing answer's `fromAsset` for the origin (still checked against the saved one) |
| `destinationAddress` | ✅ swap-describing `toAddress`, else 💾 saved `destinationAddress` |
| `amountInFormatted` / `depositedAmountFormatted` | ✅ swap-describing `fromAmount`, else 💾 saved `amountInFormatted` / unset |
| `amountOutFormatted` | ✅ swap-describing `toAmount` (last destination leg first), else 💾 the saved quote amount |
| `status` | ✅ mapped from a swap-describing `status`; a deposit-only answer is `PENDING`/`EXPIRED`, or 💾 the saved `SUCCESS`/`REFUNDED`/`FAILED` |
| `refundedFormatted` | ✅ `toAmount` of a `refunded` swap, else 💾 the saved `refundedAmountFormatted` of a swap saved as `REFUNDED` |
| `amountInUsd` / `amountOutUsd` | 💾 saved `amountInUsd`/`amountOutUsd` (quote-time prices); 🟡 amounts × the loaded prices on older records |
| `maxSlippage` | 💾 persisted slippage tolerance |
| `amountInFee` | 💾 saved `totalFees` in ZEC (network fee + every itemised provider fee, as the review screen showed), else the affiliate fee |
| `timestamp` | 💾 the record's `lastUpdated` |
| `deadline` | 💾 persisted quote deadline |
| `mode` / `isSlippageRealized` | 🟡 constant `EXACT_INPUT` / always `false` |

## 9. Fee model

`route.fees` (and `route.legs[].fees`) is a list of fee objects. **Verified shape** (live Maya
quote/swap): `{ "type", "amount", "asset", "chain", "protocol" }` — e.g.
`{"type":"inbound","amount":"0.0006","asset":"ZEC.ZEC","chain":"ZEC","protocol":"MAYACHAIN_STREAMING"}`.
Observed `type` values for Maya: **`liquidity`, `outbound`, `affiliate`, `service`, `inbound`**.
`meta.affiliateFee` and the `affiliate` entries are `0` today; the affiliate is configured in the dashboard,
never per request, and no bps is hardcoded in the app.

The **`inbound` fee is denominated in the sell asset** (e.g. `0.0006 ZEC` on a ZEC→BTC swap) and the
output-side fees (`liquidity`/`outbound`/`service`/`affiliate`) in the buy asset; all of them are taken by Maya
from the swap, and `expectedBuyAmount` is the amount after them, so the aggregator compares it directly. The
app prices every entry in USD with `meta.assets[].price` and shows the sum next to the network fee as
"Total fees"; nothing is added to what the wallet sends.

## 10. Route legs

`route.legs[]` describes each hop of a (possibly multi-step) route. Each leg:
`chainId`, `hash`, `block`, `type`, `status`, `trackingStatus`, `fromAsset`, `fromAmount`,
`fromAddress`, `toAsset`, `toAmount`, `toAddress`, `finalisedAt`, `meta`, `payload`. For a
single-hop Maya ZEC→token swap expect one leg.

## 11. Maya Protocol (Maya DEX) specifics

| | |
|---|---|
| **Provider identifier** | **`"MAYACHAIN_STREAMING"`** in `/v3/quote` `providers` and `route.providers` (verified). `"MAYACHAIN"` is **only** the `/tokens?provider=` namespace — not a valid quote provider (`providers:["MAYACHAIN"]` → `noRoutesFound`). |
| **Liquidity fee** | ~10–20 bps (0.10–0.20%), dynamic with pool depth |
| **Outbound fee** | Network-specific, scales with congestion |
| **Markup** | None — SwapKit passes Maya's native fees through transparently |
| **Swap modes** | **Exact-input only** (`sellAmount` → `expectedBuyAmount`); no exact-output (see §6) |
| **Zcash** | ✅ Shielded ZEC sold via a two-output deposit: the value to Maya's transparent vault and a zero-valued memo note to Maya's unified address (§7); `ZEC.ZEC`, chain id `zcash` |
| Other chains | BTC (Taproot+), ETH/ERC-20, BSC/BEP-20, DASH, KUJI/USK, Arbitrum, Radix (XRD) |

Maya's predictable, tight fee band is one reason it's an attractive second route for ZEC.

## 11a. Flashnet specifics

**Status: switched off in the app, shielded flow unconfirmed** (verified against the live API on 2026-10-15, no
funds moved). The app keeps Flashnet's config but does not query it until SwapKit confirms the shielded flow.

| | |
|---|---|
| **Provider identifier** | `"FLASHNET"`, both the `/tokens?provider=` namespace and the `/v3/quote` provider id; `GET /providers` lists it with chain ids including `zcash`. |
| **Catalog** | About 210 tokens: `ZEC.ZEC` (8 decimals), `BTC.BTC`, ETH/ARB/BASE/OP/POL/BSC/AVAX/MONAD/HYPEREVM/TON/TRON/XRP/LTC/HYPE/ARC assets, about 124 Solana tokens (mostly tokenized stocks, `SOL.AAPLx-Xs…`) and 39 `HOOD.*` assets (Robinhood chain, chain id 4663). |
| **Quote** | `providers: ["MAYACHAIN_STREAMING", "FLASHNET"]` without addresses answers one route per provider. With a `u1…` `sourceAddress` Flashnet's route is absent (Maya's is present). With a `t1…` source Flashnet routes. |
| **Swap** | `/v3/swap` of a ZEC→BTC Flashnet route from a `t1…` source fails with `quoteError "Unknown Error"`. No `shieldedMemo` or memo has been seen yet; a BTC→ZEC swap answered `txHint: "simpleTransfer"` to a `bc1p…` target. |
| **Zcash** | Shielded flow unconfirmed; SwapKit has been asked. |

Once enabled, the app treats Flashnet like Maya: a quote is offered only when `/v3/swap` returns a transparent
`inboundAddress`, a unified memo note address and a memo that passes the memo guard. Its memo amount
precision is unconfirmed, so the guard rejects every Flashnet quote until it is configured. Tokenized stocks
(`HOOD.*` and the Solana xStocks) are left out of the wallet's offer by product choice.

## 12. Token pricing

Unlike NEAR's `/v0/tokens` — where each token carries a `price` that maps straight to
`SwapAsset.usdPrice` (`NearSwapAsset.usdPrice = dto.price`) — **SwapKit's `/tokens` response has no
price field**. It returns metadata only: `chain`, `chainId`, `ticker`, `identifier`, `symbol`,
`name`, `decimals`, `logoURI`, `coingeckoId`, and optional `address`. Prices come from one of two
other places.

### `POST /price` — batch USD prices (use this for the token list)

`POST https://api.swapkit.dev/price`

| Field | Type | Req | Description |
|---|---|---|---|
| `tokens` | object[] | ✅ | Each item is `{ "identifier": "ZEC.ZEC" }` — identifiers come from `/tokens` |
| `metadata` | boolean | ✅ | **Required.** `false` → lean rows; `true` → adds a `cg` CoinGecko blob (incl. `sparkline_in_7d`). Omitting it → `400 validation_error`. |

**Verified response** — a JSON **array**, one entry per token:
```json
[ { "identifier": "ZEC.ZEC", "provider": "", "price_usd": 381.48, "timestamp": 1782723138776 },
  { "identifier": "BTC.BTC", "provider": "", "price_usd": 59817, "timestamp": 1782723138681 } ]
```
`timestamp` is ms epoch. With `metadata:true` each entry also carries a `cg` object (CoinGecko:
`id`, `name`, `market_cap`, `total_volume`, `price_change_24h_usd`,
`price_change_percentage_24h_usd`, `sparkline_in_7d`, …). Prices are CoinGecko-sourced, so `ZEC.ZEC`
resolves fine without a Maya-pool-native price.

```bash
curl -X POST "https://api.swapkit.dev/price" \
  -H "Content-Type: application/json" \
  -H "x-api-key: YOUR_API_KEY" \
  -d '{ "tokens": [ { "identifier": "ZEC.ZEC" }, { "identifier": "BTC.BTC" } ], "metadata": false }'
```

### `/v3/quote` → `meta.assets[].price` — quote-time prices

Each quote response already carries a USD `price` per involved asset (see §6, `meta.assets[]`).
Good for the two assets in a quote you're fetching anyway, but it covers **only** those two — it
can't populate the full supported-token list / asset picker, so it does not replace `/price`.

### Mapping note (MOB-1396)

`NearSwapAsset` derives `usdPrice` directly from its `NearTokenDto`; a Maya/SwapKit asset **cannot**,
because `/tokens` has no price. So `getSupportedTokens()` for SwapKit must **enrich** the list —
fetch `/tokens` (metadata) **and** `POST /price` (batch, by identifier), then carry the price as a
separate field on the asset instead of reading it off the token DTO. That's two requests, not one.
The existing `SwapRepository.refreshAssetsInternal` already drops assets whose `usdPrice` is null,
so a failed/partial `/price` call degrades gracefully (those tokens just don't appear) rather than
breaking the list. (Verified: `/price` returns a JSON array of `{identifier, provider, price_usd,
timestamp}`; `metadata` is a **required** boolean.)

### Building the token list

`getSupportedTokens(provider)` returns `/tokens?provider=MAYACHAIN` (the provider's namespace) priced by
`POST /price`. Every install shares one SwapKit API key and its rate limit, so the SwapKit catalogs refresh every
60 s (NEAR's stay at 30 s), each provider's `/tokens` list is reused for 10 minutes, and one `/price` batch names
the offered identifiers of every provider whose list has loaded and serves them all for 30 s: the providers
refreshing in the same cycle share one `/price` call. The steady load is about one `/price` call a minute and one
`/tokens` call per provider every ten minutes. A failed call is never reused, so a retry asks again. The SwapKit
repository keeps one priced list and one asset metadata cache per provider and lists them side by side.

**Use `/tokens?provider=MAYACHAIN` as the asset source — not `/swapTo`/`/swapFrom`.** Verified
(2026-06-29): the directional endpoints **cannot be scoped to Maya** (the `provider`/`providers` query
param is ignored — they always return the aggregator-wide set, ~156 assets across NEAR/SOL/ARB/…), and
for ZEC the two directional sets are byte-for-byte identical (connectivity is symmetric). Maya is
pool-based (every asset pools against CACAO), so the single `/tokens?provider=MAYACHAIN` list is the
ZEC-swappable universe. Per-pair unroutability (pool halts, dust minimums) surfaces at
quote time as `noRoutesFound` → `SwapQuoteData.Error`, not in the list.

**Filter the list before showing it:** drop `ZEC.ZEC` (the fixed counter-side) and the synthetic
`MAYA.*` entries (`MAYA.BTC/BTC`, `MAYA.CACAO`, …). Rule: `keep if !identifier.startsWith("MAYA.") &&
identifier != "ZEC.ZEC"`. As of 2026-06-29 that leaves **20** selectable assets (BTC, ETH, DASH, RUNE,
KUJI, XRD, ARB.ETH + ARB/ETH ERC-20s such as USDC/USDT/WBTC/wstETH/GLD/LEO/TGT/YUM/MOCA/LLD). Native
decimals vary (ZEC/BTC/RUNE 8, ETH/XRD/wstETH 18, USDC/USDT/KUJI 6, LEO 3); the `MAYA.*` synthetics are
8 and `MAYA.CACAO` is 10 — another reason to read `decimals` per asset, never assume.

A partial `/price` failure degrades gracefully — the asset refresh already drops null-price assets.

## 13. How this maps onto the app's swap layer

The app abstracts a quote source behind `SwapRepository`, whose request can settle to several quotes:

```kotlin
interface SwapRepository {
    val providers: List<SwapProvider>
    val quotes: Flow<List<SwapQuoteData>?> // one result per provider that answered
    val quote: Flow<SwapQuoteData?>         // the selected one of quotes
    fun selectProvider(provider: SwapProvider)
    /* assets, quote requests, submitDepositTransaction, checkSwapStatus, … */
}
```

NEAR is `SwapRepositoryImpl` over `NearSwapDataSource` (one quote per request); SwapKit is
`SwapkitSwapRepositoryImpl` over one `SwapkitSwapDataSource` for every SwapKit-routed provider.

- **`KtorSwapkitApiProvider`** — Ktor client hitting `/tokens`, `/price`, `/v3/quote`, `/v3/swap`, `/track`
  with the `x-api-key` header through the Tor-aware `HttpClientProvider`.
- **`SwapkitSwapDataSource`** — one data source for every SwapKit-routed provider, each driven by its
  `SwapkitProviderConfig` (tokens namespace, quote provider ids, excluded assets, memo amount precision and
  short codes, the `/track` chain id). `requestQuotes` makes one `/v3/quote` naming every provider's quote ids,
  assigns each route naming exactly one configured provider to that provider by `route.providers` and builds and
  checks that provider's quote; a provider
  without a route has no result. Maya is `SwapkitProviderConfig.MAYA`; another SwapKit-routed provider is a
  `SwapProvider` entry plus a config in `SwapkitProviderConfig.ALL`.
- **Aggregator** — `SwapAggregatorRepository` holds two sources, NEAR and SwapKit, sends swaps from ZEC to both,
  concatenates their quotes, selects the higher "You get" across all of them and lets the Comparison view
  switch; swaps into ZEC and Pay go to NEAR alone. Each source resolves its own fresh ZEC address per request.
- **Asset list** — `/tokens?provider=<namespace>` + `POST /price` on every refresh per provider; the SwapKit
  repository keeps a priced list and a metadata cache per provider.

## 14. Open questions

- **Ledger receiver** — confirm on a device that the SDK pays the memo note to Maya's unified address through
  its Orchard (since NU6.3, Ironwood) receiver for a Ledger account (a Sapling output fails with `SaplingPresent`).
- **Memo note in the Ironwood bundle** — since NU6.3 the zero-valued memo note is an Ironwood output, not an
  Orchard one (§7); confirm with SwapKit/Maya that Maya reads its memo.
- **Hardware signers** — confirm Keystone and the Ledger Zcash app sign a transparent output plus a zero-valued
  shielded memo output (§7).
- ~~**Transaction id byte order**~~ — resolved 2026-10-15: `/track` resolves the display-order id the SDK's
  `txIdString()` produces, as a real mined Maya deposit showed (§8).
- **Refunds to a unified address** — confirm with SwapKit how a refund to the memo's unified address is paid.
- **Memo short codes** — the app maps Maya's documented short names plus the live `c`; any other short code is
  rejected until mapped.
- **Tie-breaker** — when Maya and NEAR return identical "You get", which one is selected by default.
- **Flashnet shielded flow** — whether Flashnet can sell ZEC from a `u1…` source with a memo note deposit,
  and its memo format and amount precision (§11a).
- **Tor latency** — the quote→swap path is two sequential round-trips over the Tor-aware client.

## Sources

- [SwapKit API — Introduction](https://docs.swapkit.dev/swapkit-api/introduction)
- [SwapKit API — `/v3/quote`](https://docs.swapkit.dev/swapkit-api/v3-quote-request-a-swap-quote)
- [SwapKit API — Quote and Swap implementation flow](https://docs.swapkit.dev/swapkit-api/quote-and-swap-implementation-flow)
- [SwapKit API — `/track`](https://docs.swapkit.dev/swapkit-api/track-request-the-status-of-a-swap)
- [SwapKit API — Swap Types](https://docs.swapkit.dev/swapkit-api/swap-types)
- [SwapKit — Zcash shielded and unified addresses](https://docs.swapkit.dev/guides/chain-specific-guides/zcash-shielded-and-unified-addresses)
- [SwapKit — Maya Protocol](https://swapkit.dev/maya-protocol/)
- [SwapKit docs — full export](https://docs.swapkit.dev/llms-full.txt)
- Authoritative schema (verify field names): `https://api.swapkit.dev/docs/json`
- Internal: `SwapDataSource.kt`, `SwapkitSwapDataSource.kt`, `SwapkitProviderConfig.kt`, `SwapkitApiProvider.kt`, `SwapkitSwapRepositoryImpl.kt`, `SwapAggregatorRepository.kt` (ui-lib)
