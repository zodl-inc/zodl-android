# SwapKit Spec (Maya DEX) — MOB-1396 implementation spec

> **Status: implemented.** Describes the shipped design: Maya (via SwapKit) sells ZEC with a two-output deposit,
> the value to Maya's transparent vault and a zero-valued memo note to Maya's unified address, for Zashi,
> Keystone and Ledger accounts.
>
> Companion to [SwapKit API (Maya DEX).md](SwapKit%20API%20%28Maya%20DEX%29.md) — that doc is the *external*
> SwapKit/Maya API reference (endpoints, field shapes, live-verified quirks). **This** doc is the *internal*
> build spec: how the SwapKit-routed providers and the swap aggregator slot into the app's swap layer.
>
> Ticket: **MOB-1396 — build Swap Aggregator (Maya DEX via SwapKit)**. The app keeps NEAR Intents (1Click) as
> provider A and adds Maya (SwapKit) as provider B. For a swap from ZEC both quotes are fetched in parallel, the
> better "You get" is selected by default, and the Comparison view lets the user pick the other one.

---

## 0. Scope

| Flow | Providers |
|---|---|
| Swap **from** ZEC (`EXACT_INPUT`) | NEAR + Maya, aggregated |
| Swap **into** ZEC (`FLEX_INPUT`) | NEAR only — Maya does not buy ZEC for the wallet |
| Pay / Crosspay (`EXACT_OUTPUT`) | NEAR only — Maya has no exact-output quotes |

Maya is live for **shielded** ZEC: the wallet sells ZEC from its shielded pool and Maya refunds to the wallet's
unified address. Further SwapKit-routed providers are added as configuration of the same SwapKit source
(§3): a `SwapProvider` entry with its icon and strings, and a `SwapkitProviderConfig` in
`SwapkitProviderConfig.ALL`. Flashnet is configured that way (`SwapkitProviderConfig.FLASHNET`) but switched
off — left out of `SwapkitProviderConfig.ALL` — until SwapKit confirms its shielded flow (§3a).

---

## 1. Architecture overview

The `SwapRepository` abstraction hides the provider. The aggregator holds two **quote sources**, NEAR and
SwapKit, each a `SwapRepository`. A source can return several quotes, one per provider it routes: every
`SwapRepository` exposes `quotes` (the results of the current request, one per provider that answered) and
`quote` (the selected one of them), and `selectProvider` chooses among them. NEAR's list has one entry; the
SwapKit source asks every SwapKit-routed provider with one `/v3/quote`.

```
SwapRepositoryImpl(NEAR) ── NearSwapDataSource ── KtorNearApiProvider (1Click)
SwapkitSwapRepositoryImpl ── SwapkitSwapDataSource(SwapkitProviderConfig.ALL) ── KtorSwapkitApiProvider
SwapAggregatorRepositoryImpl(listOf(NEAR source, SwapKit source)) ── merges assets, concatenates quotes

Swap screen → SwapAggregatorRepository (the default SwapRepository binding)
Pay  screen → assets from SwapRepository(named NEAR); quotes through the aggregator's NEAR-only exact output
```

`SwapRepository(named(provider))` resolves to the source that owns the provider: `NEAR` to the NEAR source,
`MAYA` (and every provider of `SwapkitProviderConfig.ALL`) to the SwapKit source. Submission, status and
support lookups of a swap are routed the same way by the provider its quote or metadata names.

Pay reads its asset universe from the NEAR source but requests quotes through the aggregator, whose
exact-output request clears every other source first, so the shared quote screen can never show a stale
Maya quote under Pay.

---

## 2. Models

- **`SwapProvider`** — `NEAR("near")`, `MAYA("maya")`. `value` is persisted in the swap metadata and names the
  asset cache, so it never changes. `isDepositAddressShared` is true for Maya: every Maya swap deposits to the
  same address, so Maya swaps are told apart by their deposit transaction (§7).
- **`ProviderSwapAsset`** — a `SwapAsset` quoted by exactly one provider. `NearSwapAsset` and
  `SwapkitSwapAsset` implement it; `SwapkitSwapAsset` carries its `provider` from the config.
- **`CompositeSwapAsset`** — one picker row per token: the aggregator groups provider assets by
  `swapMergeKey` (`chain:token`, lowercase) and merges within a group by identity. SwapKit assets merge by their
  `swapIdentifier` (the provider-independent `CHAIN.TICKER[-CONTRACT]`, uppercase), so two contracts sharing a
  ticker never merge. A NEAR asset joins the SwapKit asset of its `swapContract` when its id encodes one (the
  Omni-bridged `nep141:<chain>-0x<address>.omft.near` form), else the single SwapKit asset of its (chain, token)
  that exposes no other contract; NEAR's `/tokens` `contractAddress` is not read, and its other ids (native tokens,
  hashed or other bridges' ids) expose no contract. An ambiguous match (several candidates, or two NEAR assets for
  one) keeps the assets apart, and the picker then appends the shortened contract to the chain of every row that
  shares its (chain, token) with another row (`sharedMergeKeys`). The composite's ticker, name, icon, price,
  decimals and chain come from its first sub-asset with a positive price, NEAR's first, so cached unpriced
  metadata of one provider never hides another provider's live price. Its `assetId` concatenates the sub-asset
  ids and changes when a provider joins or leaves, so a selection is matched across catalog refreshes by
  `findSameAsset` (the same `assetId`, else a shared `providerAssetIds` entry), never by `assetId` alone.
  `subAssetFor(provider)` / `isServedBy(provider)` route a composite to each provider.
- **`SwapkitSwapQuote`** — built from `/v3/quote` + `/v3/swap`. Exact input only. `depositAddress` is Maya's
  transparent vault (`inboundAddress`), the address the value is paid to and the swap metadata saves;
  `depositMemoAddress` is Maya's unified address (`shieldedMemo.unifiedAddress`), the target of the zero-valued
  memo note; `depositMemo` is the swap memo; `swapId` and `trackingChainId`
  (`zcash`) are kept for tracking. `deadline` is the `/v3/swap` `expiration` (unix seconds, about 75 minutes
  out); a 75-minute fallback applies only if it is ever absent. Fees: see §5.
- **`SwapQuote.depositMemo` / `depositMemoAddress` / `swapId` / `trackingChainId`** — default to null; NEAR keeps
  a plain send with an empty memo to its per-swap deposit address.

---

## 3. The SwapKit data source

One `SwapkitSwapDataSource(configs: List<SwapkitProviderConfig>, …)` serves every SwapKit-routed provider
(`SwapkitProviderConfig.ALL`). Each provider's config holds everything that differs between providers:

| Field | Maya | Flashnet |
|---|---|---|
| `tokensNamespace` (`/tokens?provider=`) | `MAYACHAIN` | `FLASHNET` |
| `quoteProviders` (`/v3/quote` `providers`, the route must carry one) | `MAYACHAIN_STREAMING` | `FLASHNET` |
| `excludedIdentifierPrefixes` | `MAYA.` | `HOOD.` |
| `excludedIdentifierPatterns` | none | `^SOL\.[^-]+x-Xs` (Solana xStocks, dotted tickers included) |
| `memoAmountDecimals` (memo amounts are 1e8 base units) | `8` | `null` (unconfirmed: the guard rejects every quote) |
| `memoAssetShortCodes` | `a` `ARB.ETH`, `b` `BTC.BTC`, `c`/`m` `MAYA.CACAO`, `d` `DASH.DASH`, `e` `ETH.ETH`, `k` `KUJI.KUJI`, `r` `THOR.RUNE`, `x` `XRD.XRD`, `z` `ZEC.ZEC` | none |
| `trackChainId` (`/track` `chainId`) | `zcash` | `zcash` |

- **`getSupportedTokens(provider)`** — `/tokens?provider=<namespace>` enriched with `POST /price`, per provider.
  The SwapKit catalogs refresh every 60 s (NEAR's every 30 s); a provider's `/tokens` list is reused for 10
  minutes and one `/price` batch (30 s) serves every provider refreshing in the same cycle, so the shared API key
  sees about one `/price` call a minute.
  Each provider keeps its own catalog and asset cache (`swap_asset_metadata_cache_maya_v1` for Maya,
  `swap_asset_metadata_cache_flashnet_v1` for Flashnet, NEAR keeps `swap_asset_metadata_cache_v1`); the SwapKit
  source lists every provider's assets side by side, each naming its provider, so the aggregator merges them into
  composites with NEAR's.
- Every SwapKit-routed provider sells ZEC with an exact input through a two-output deposit: the value to the
  shared transparent vault (`inboundAddress`) and a zero-valued memo note to the provider's unified address
  (SwapKit's [Zcash shielded and unified addresses guide](https://docs.swapkit.dev/guides/chain-specific-guides/zcash-shielded-and-unified-addresses)).
  Maya ignores a shielded deposit without the vault output; there is no single-send path.
- **`requestQuotes`** — rejects a gift card link first, then requires ZEC as the origin of every provider's
  pair (exact input only). The providers asked (only providers whose catalog has the pair) are grouped by the two
  SwapKit identifiers of their pair, which are provider-independent, so normally there is one group; each group
  gets one `/v3/quote` naming its providers' `quoteProviders`, run concurrently, with `sourceAddress` = one fresh
  unified address of the wallet for the whole request. A group whose request fails (or gets no route) gives each
  of its providers that failure while another group answered; when no group answered, the first failure fails
  the request. Each returned route is assigned to a provider of its group by
  `route.providers`: only a route naming exactly one configured provider is used, the first such route per
  provider, so no route is built twice; its `sellAsset`/`buyAsset`
  must echo the request, and that provider's quote is built with its own `/v3/swap` (`disableBuildTx: true`)
  and checked with its own config. A provider SwapKit returned no route for has no result — no error; only
  when no provider answered at all does the request fail (mapped error code, else
  `SwapRouteNotFoundException`).
- **Fail closed** with `SwapQuoteUnusableException` (generic quote error) when `txHint` is not
  `transferWithMemo`, `inboundAddress` is missing or not a plain **Transparent** address (`targetAddress` is never
  a fallback), `shieldedMemo.unifiedAddress` is missing or not a **Unified** address, the memo is blank
  or over 512 bytes (`Memo.MAX_MEMO_LENGTH_BYTES`), the memo is not a swap instruction, or no slippage floor
  (`expectedBuyAmountMaxSlippage`) is given.
- **Memo guard** (`requireSwapkitMemoMatchesRequest`, security) — the memo
  `=:<asset>:<destination>/<refund>:<minOut>/<interval>/<quantity>:<affiliates>:<fees>` alone instructs Maya,
  so the quote is rejected as a `SwapQuoteMismatchException.Rejected` (MOB-1340 mismatch sheet) unless the asset
  is the buy asset (`DESTINATION_ASSET`), the destination is the user's (`RECIPIENT_ADDRESS`), the refund is the
  wallet's unified address (`REFUND_ADDRESS`) and `minOut` is at least the slippage floor in base units, one unit
  of rounding allowed (`SLIPPAGE_EXCEEDED`). The rejection carries `provider = "maya"` and the `swapId`.
- **Error codes** — `sellAssetAmountTooSmall` → `QuoteLowAmountException`; `noRoutesFound` / `invalidRoute` →
  `SwapRouteNotFoundException`; `invalidSourceAddress` / `invalidDestinationAddress` →
  `SwapAddressRejectedException`; anything else propagates as `ResponseWithSwapkitErrorException`.
- **No deposit submission** — `SwapkitSwapRepositoryImpl.submitDepositTransaction` is a no-op: Maya detects
  the deposit on-chain. The deposit transaction id is
  persisted with the swap metadata instead (§7).
- **`checkSwapStatus`** — `POST /track {hash: depositTxId, chainId}` (§7), with the `trackChainId` of the
  provider the swap metadata names when the record has no chain id.

`SwapkitSwapRepositoryImpl` checks every provider's quote against the request on its own and reports a
rejection against the provider it came from, so a rejection the data source could not attach a provider to is
still reported against the right one; another provider's quote of the same request is still offered.

---

## 3a. Flashnet

**Status: off, shielded flow unconfirmed.** Flashnet is configured as the second SwapKit-routed provider
(`SwapkitProviderConfig.FLASHNET`), but it is not in `SwapkitProviderConfig.ALL`: the app does not load or price
its catalog, does not name it in `/v3/quote` and the swap info sheet shows no Flashnet logo. Re-enabling it is
adding it back to `ALL`; `SwapProvider.FLASHNET`, its strings and its icon stay, so a Flashnet record still names
its provider. While it is off, no asset cache is registered for it, and a leftover Flashnet swap record is never
polled (neither in the activity list nor on the detail) and keeps its saved status, which the detail shows as it
is rather than as a status still loading. Once enabled, its catalog is loaded from `/tokens?provider=FLASHNET` and
it is asked in the same `/v3/quote` as Maya (`providers: ["MAYACHAIN_STREAMING", "FLASHNET"]`); a route naming
`FLASHNET` alone is Flashnet's. The rest of this section describes it in that state.

- **Safety.** A Flashnet quote goes through exactly Maya's checks: `/v3/swap` must answer `txHint:
  "transferWithMemo"` with a transparent `inboundAddress`, a `shieldedMemo.unifiedAddress` and a memo that fits
  a shielded output, and the memo guard must accept the asset, the destination, the wallet's unified refund
  address and the slippage floor. Anything else makes Flashnet's quote unusable for that request. Flashnet has no known memo short codes, so its memo must name the buy asset by its
  identifier, a contract suffix or a bare `CHAIN.TICKER` the catalog lists once. The precision of its memo
  amounts is unconfirmed, so `memoAmountDecimals` is `null` and the guard fails closed: after the asset and
  address checks (a memo paying elsewhere is still a mismatch) every Flashnet quote is unusable, because a wrong
  assumed precision (e.g. 18 instead of 8) would let a memo with a far lower limit pass the slippage check.
- **What happens today.** With the wallet's `u1…` address as `sourceAddress`, SwapKit returns no Flashnet route,
  so Flashnet has no entry and the user sees NEAR and Maya as before. With a transparent source Flashnet does
  route, but `/v3/swap` fails (`quoteError "Unknown Error"`); the wallet never quotes from a transparent source
  anyway. Flashnet's `/v3/swap` shape for a shielded source is unknown; if it ever answers without a vault and a
  memo note address, its quote stays unusable rather than offered. A failing Flashnet catalog never hides Maya's or
  NEAR's assets.
- **Asset filter (product choice).** Tokenized stocks are left out of Flashnet's offer: every `HOOD.*` asset
  (the Robinhood chain: tokenized stocks, ETFs and memecoins, plus `HOOD.ETH`/`HOOD.USDG`) and the Solana xStocks,
  whose identifiers name a ticker ending in `x` and a mint starting with `Xs` (`SOL.AAPLx-Xs…`). Natives and
  stablecoins stay offered. Both rules live in `SwapkitProviderConfig.FLASHNET` and are easy to change.
- **Tracking.** By deposit transaction id (`isDepositAddressShared = true`), `/track` with chain id `zcash`, like
  Maya. The provider's expired-swap copy is the same "deposit not seen" message as Maya's.
- **Icon.** `ic_provider_flashnet` is a neutral placeholder pending design.

---

## 4. Aggregator

`SwapAggregatorRepositoryImpl` behaviour:

- **Dispatch is synchronous.** Each source request marks its source `Loading` before returning, so every
  participant is `Loading` by the time `requestExactInputQuote` returns. A source gets the part of the selected
  composite its providers quote: NEAR its sub-asset, SwapKit the composite of its providers' sub-assets.
  Sources that cannot serve the asset are cleared.
- **Quotes.** `quotes` concatenates the sources' results — one per provider that answered — and `quote` is
  the selected one across all of them.
- **No stale replay.** `quotes` and `quote` are cold combines over the sources' state, so a new collector
  always reads the current round.
- **Into ZEC and exact output are NEAR only**, every other source cleared first. When no source serves the
  pair the round settles to `SwapQuoteData.Error(SwapPairUnsupportedException)` instead of hanging the caller.
- **Selection** (`selectSwapQuote`, shared by the sources and the aggregator). The user's selected provider
  when it succeeded, else the higher "You get". A gift card rejection wins over every success; without a
  success, a mismatch rejection is reported ahead of other errors so the mismatch sheet shows, then an error the
  user can act on (amount too low, a rejected address or gift card link, a NEAR error message other than the
  generic "failed to get quote") ahead of a generic one, whatever order the sources answered in.
- **Slow sources.** A source still loading 15 s into a round, once another source offered a quote, is settled
  as a `SwapQuoteTimeoutException` and its request cancelled. The timeout applies per source, so the SwapKit
  source's providers time out together; a source is re-read right before it is timed out, so one that settled
  in the meantime keeps its result.
- **Assets.** Whatever every source has loaded is merged; a source without data never blocks the others, and
  the merged snapshot is loading while any source is. Once none is, an error is kept only when the merged data
  has no usable live prices (MOB-1923). A source (or, inside the SwapKit source, a provider) that stopped
  loading without usable live prices — its live load failed over cached metadata — lists only its priced assets
  while another one is live, so an asset it alone listed is not offered unquotable and a composite keeps its other
  sub-assets; with nothing live, the cached metadata stays next to the error and its retry. The SwapKit source's
  ZEC is one asset per provider; the merged ZEC holds one sub-asset per provider.
- A source none of whose providers has its ZEC asset loaded settles to `Error(SwapAssetsUnavailableException)`.

---

## 5. Fees

`fees[]` is itemised (inbound fee in ZEC, liquidity/outbound/service fees in the buy asset). Each entry is priced
in USD with the quote-time `meta.assets[].price` (or the asset prices) and summed into `providerFeesUsd`; the
`affiliate` entries form `affiliateFeeUsd`. Maya takes its fees, the affiliate share included, from the swap
itself, so nothing is added to what the wallet sends: the total is the exact input plus the network fee. Total
fees in ZEC are the network fee plus `providerFeesUsd` at the quote's ZEC rate, matching NEAR's "Total fees"
row. `meta.affiliateFee` and the affiliate fee entries are 0 today.

---

## 6. Proposal, provider switch, confirm and deadline

- **Addresses.** Every quote source asked uses `AccountDataSource.requestNextShieldedAddress()` (a fresh unified
  address) as the ZEC side: the refund of a swap from ZEC, the destination of a swap into ZEC. NEAR and SwapKit
  each resolve their own; the providers of one SwapKit request share that request's address.
- **`CreateSwapProposalUseCase`** — clears the Zashi, Keystone and Ledger proposals, then builds the deposit
  through the selected account's pipeline (`ZashiProposalRepository`, `KeystoneProposalRepository` + PCZT,
  `LedgerProposalPipeline` + PCZT):
  - a quote without `depositMemoAddress` (NEAR):
    `ZecSend(destination = depositAddress, amount = exact amountIn, memo = Memo(depositMemo ?: ""))`, unchanged;
  - a quote with one (Maya, exact input only): the two-payment ZIP-321 request of `SwapMemoNoteDepositRequest`,
    built with the ZIP-321 library, `address.1` = the vault with `amount.1` = the exact input and no memo,
    `address.2` = Maya's unified address with `amount.2=0` and `memo.2` = the base64url swap memo, proposed with
    `proposeFulfillingPaymentUri` (`createExactInputMemoNoteSwapProposal`). The proposal is an
    `ExactInputSwapTransactionProposal` whose destination and amount are the vault payment and whose `memoNote`
    is the memo note, both read back from the request handed to the SDK. librustzcash accepts a zero-valued
    payment to a shielded recipient. Since NU6.3 it builds every payment to an Orchard receiver in the Ironwood
    bundle (the Orchard turnstile), so the memo note is an Ironwood output; whether Maya reads the memo of an
    Ironwood output is an open question with SwapKit/Maya and is not worked around.

  The memo travels in the proposal, so it reaches the Keystone PCZT and the Ledger. A printable-ASCII memo needs
  Ledger Zcash app 3.9.2 or later; an older app surfaces as the existing app-too-old error.
- **`SelectSwapProviderUseCase`** — Comparison tap: clears every proposal, selects the provider, rebuilds the
  proposal for the newly shown quote, with the same error routing as a quote request.
- **Confirm gating** (`SwapQuoteVM` / `SwapQuoteVMMapper`) — only a proposal that pays the shown quote
  (`SwapTransactionProposal.pays`: same provider, deposit address and exact input; for a quote with a memo note
  address, no memo on the vault output and a memo note of zero ZEC to that address carrying exactly the deposit
  memo, for any other quote no memo note and the same memo) is used for totals and
  fees; Confirm is enabled only with it and shows loading while it is being built. A swap into ZEC needs no
  proposal.
- **Deadline** (`ExpiredSwapQuoteGuardUseCase`) — checked when Confirm is pressed and again before a Keystone or
  Ledger signed deposit is broadcast: past `quote.deadline` the quote and every proposal are dropped, the user
  goes back to the swap or pay form and sees the quote-unavailable error, so confirming again re-quotes.

---

## 7. Tracking and metadata

`SwapMetadataV3` / `TransactionSwapMetadata` gain additive nullable fields (no new metadata version, existing
JSON names unchanged; NEAR records leave them null): `depositTxId`, `chainId`, `swapId`, `slippage`, `deadline`,
`affiliateFee`, `amountInFormatted`, `destinationAddress`, `refundAddress` (the wallet address the memo names for a
refund), `amountInUsd` and `amountOutUsd` (the USD values at the quote's prices, so an old swap never shows today's
prices), `fromAssetId` and `toAssetId` (the provider's identifiers of both assets, `originAssetId` and
`destinationAssetId` on `TransactionSwapMetadata`), `quotedAmountOutFormatted` (the amount the quote expected,
kept because `amountOutFormatted` becomes the amount actually received) and `refundedAmountFormatted` (the amount
refunded, saved by status polling with a `REFUNDED` status and kept by later updates that report none, so a kept
refunded record still shows it). A record written before a field existed decodes with it null; a refunded record
without a refunded amount shows no refunded amount row.

- **Key.** `swapKey` is the deposit transaction id for a provider with a shared deposit address (Maya), the
  deposit address otherwise (NEAR). Records are added/replaced, updated and merged across metadata files by
  `swapKey`.
- **Write.** `ProcessSwapTransactionUseCase` saves a Maya swap with the last transaction id of the submit result
  (the one paying the deposit address; both outputs of the two-output deposit are in that one transaction), the
  vault as its deposit address, the tracking chain id, swap id, slippage, deadline, affiliate fee, amount
  sent, destination and refund addresses, both quote-time USD values, both asset identifiers and the quoted amount
  received. A Maya swap without a created transaction
  is not saved — nothing could track it.
- **Lookup.** A transaction's swap is matched by `depositTxId` first; a swap without one by deposit address,
  except for a provider with a shared deposit address. `GetSwapStatusUseCase`, the transaction detail and the
  activity status updater all key on `swapKey`. The transaction detail shows such a swap's saved deposit address
  (the vault) as its deposit address rather than the transaction's displayed recipient, which may be the memo
  note's unified address; the deposit's memo row still shows the swap memo.
- **Status.** `/track {hash, chainId: "zcash"}`; an unknown hash answers `txNotFound`. The transaction id is the
  SDK's `txIdString()`, i.e. display (explorer) byte order. `/track` echoes no quote, so `maxSlippage`,
  `amountInFee` (the saved total fees in ZEC, else the affiliate fee), `timestamp` and `deadline` come from the
  persisted record, and the USD values from the saved quote-time values (the loaded prices on older records); the
  USD value received is scaled by the amount actually received over `quotedAmountOutFormatted`, and used as saved
  on a record without it. Both assets are resolved from the loaded catalog by the saved identifiers, so two assets
  sharing a ticker and a chain are told apart; a record without them, or whose identifier the catalog no longer
  lists, falls back to the first asset of the saved ticker and chain.
- **Polling cadence.** `/track` shares the one SwapKit key, so a SwapKit swap's status is polled with a backoff
  by the time since its deposit was saved: the activity list checks it at most every 15 s for the first 5
  minutes, then every 60 s, then every 5 minutes after 30 minutes, setting a check that is not due aside instead of
  holding up the pipeline; the transaction detail polls it every 30 s or that interval, whichever is longer. A
  failed lookup on the detail shows its error and is retried after 30 s, doubling per further failure up to 5
  minutes, and the next success clears it. NEAR keeps its cadence: 15 s in the activity list, 30 s on the detail,
  stopping at the first error.
- **Deposit-only answers.** Until Maya observes the deposit, `/track` describes only the ZEC send (`type`
  `native_send`, `ZEC.ZEC` on both sides, `-1` amounts, `status` `completed` once the send is mined; API doc §8).
  Such an answer, any shape that does not describe the swap to the destination asset (top level or last leg), or
  a `txNotFound` error (a hash SwapKit has not indexed: a deposit saved although its submission failed, one that
  expired unmined, or one just broadcast) leaves the swap `PENDING` — `EXPIRED` once the deadline plus one hour
  has passed, with the once-per-session re-check of an expired swap — and the detail, the activity row and the
  support email render from the saved metadata alone. Only a swap-describing answer's status (`completed` →
  `SUCCESS`, `refunded` → `REFUNDED`, `failed` → `FAILED`, `swapping` → `PROCESSING`, anything else `PENDING`),
  sold asset and amounts are used, and only it is checked against the saved assets. SwapKit logs a `txNotFound`
  answer as a warning with the hash and the chain id, as a hash sent in the wrong form would get it too.
- **A finished swap never moves back.** A swap saved as `SUCCESS`, `REFUNDED` or `FAILED` keeps that status, its
  saved assets and its saved amounts whenever `/track` answers without an outcome: `txNotFound` (an indexer outage
  or a pruned hash), a deposit-only answer, or a swap-describing answer still in progress. Opening the detail
  therefore never rewrites it to `EXPIRED` or `PENDING`; an answer reporting another outcome is still taken.

---

## 8. UI

- **Quote screen.** One quote → single-provider layout; two or more → `Breakdown | Comparison` tabs with one row
  per provider; the header shows the selected provider's icon. Only swaps from ZEC can have two quotes.
- **Swap screen.** A swap into ZEC picks from NEAR's assets alone; switching to it drops a Maya-only selection,
  and a Maya-only asset is never preselected for it. The copy is unchanged from main ("Address", "Slippage
  tolerance", the swap info message with the $300 refund sentence) plus a neutral line that quotes may come from
  several swap providers.
- **Info sheet.** Shows the logos of every active provider (Maya, NEAR); a provider switched off, Flashnet today,
  is left out.
- **Transaction detail.** A swap whose deposit carries a memo (Maya, Flashnet) shows it under "Message" after the
  details, a tap copying it; a NEAR swap, whose deposit has no memo, shows no message section.

---

## 9. Open points

- **Ledger Orchard receiver** — the receiver choice for a unified address is made by the SDK's proposal builder,
  which prefers Orchard (since NU6.3, Ironwood). Confirm on a device that a Maya deposit from a Ledger account
  signs without `SaplingPresent`.
- **Hardware signers and the two-output deposit** — confirm on a device that Keystone and the Ledger Zcash app
  sign a transaction with a transparent output to the vault plus a zero-valued shielded memo output.
- **Memo note in the Ironwood bundle** — confirm with SwapKit/Maya that Maya reads the memo of the zero-valued
  note now that it is an Ironwood output rather than an Orchard one.
- **Transaction id byte order** — the app sends the display-order id to `/track`; confirm with a real deposit
  that SwapKit resolves it.
- **Refund semantics** — the memo refund is the wallet's unified address; confirm with SwapKit how a refund to a
  unified address is paid (receiver choice) on a real refunded swap.
- **Memo short codes** — Maya's documented short names are mapped, plus `c` for CACAO as live memos write it;
  another short code fails closed as a destination-asset mismatch until it is added to the config. A token is
  accepted by its bare `CHAIN.TICKER` only while the provider's catalog lists one asset under it, since Maya
  resolves a bare or shortened token to its deepest pool.
- **Tie-breaker** for identical "You get" amounts and persistence of a manual provider choice across swaps.
- **Flashnet shielded flow** — SwapKit has been asked how Flashnet sells shielded ZEC; until a `u1…` source gets
  a Flashnet route whose `/v3/swap` returns a vault and a memo note address, Flashnet stays off (§3a). Its memo format is
  assumed to follow Maya's; its amount precision must be confirmed and set before any Flashnet quote can pass.

---

## Sources

- [SwapKit API (Maya DEX).md](SwapKit%20API%20%28Maya%20DEX%29.md) — external API reference.
- Linear **MOB-1396** + Figma `191-17420`.
- Codebase: `SwapkitSwapDataSource.kt`, `SwapkitProviderConfig.kt`, `SwapkitSwapMemo.kt`,
  `SwapAggregatorRepository.kt`, `SwapkitSwapRepositoryImpl.kt`, `SwapAssetCatalog.kt`,
  `CreateSwapProposalUseCase.kt`, `SwapMemoNoteDepositRequest.kt`, `ProposalDataSource.kt`,
  `SelectSwapProviderUseCase.kt`, `ExpiredSwapQuoteGuardUseCase.kt`, `ProcessSwapTransactionUseCase.kt`,
  `MetadataRepository.kt`.
