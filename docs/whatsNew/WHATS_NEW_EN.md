# Changelog

All notable changes to this application will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this application adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Supported section titles:

- Added, Changed, Fixed, Removed

**Please be aware that this changelog primarily focuses on user-related modifications, emphasizing changes that can
directly impact users rather than highlighting other key architectural updates.**

## [Unreleased]

## [3.25.1 (4654)] - 2026-12-30

### Added:

- When Tor may be slowing your sync, Zodl now offers to turn it off.

### Changed:

- We redesigned the “Can’t connect over Tor” message. Turn Off Tor now keeps Tor off until you turn it on again.
- Currency Conversion now pauses when Tor is off on a public or manual server. Amounts show in ZEC until you turn on Tor or Private connection.

### Fixed:

- We fixed an issue where password managers could offer to save your recovery phrase.

## [3.25.0 (4637)] - 2026-12-29

### Added:

- We added support for 12- and 18-word recovery phrases.
- We added the option to lock a small Sapling balance (under 0.01 ZEC) or migrate it anyway.

### Changed:

- We improved connection handling, so Zodl tells you if the server, Tor or your internet is down.
- We made sync and sending over Tor faster.

### Fixed:

- We fixed an issue where the app could close on wallets with a long history.
- We fixed issues with interrupted swaps and payments wrongly shown as failed.

## [3.24.0 (4530)] - 2026-12-22

### Added:

- We added a fast way to migrate your funds from Sapling to Ironwood in a single transfer. A more private way is coming in a future update.

## [3.23.0 (4446)] - 2026-12-18

### Added:

- We added full NU8 support with Post Quantum (PQ) transparent addresses. In More → Post Quantum, choose which funds to move from each pool. PQ transparent funds are public, and Zodl warns before a payment uses them.
- We added post-quantum encryption to Private connection.

### Changed:

- New shielded addresses no longer include a Sapling receiver.

### Fixed:

- We fixed sending from a Ledger and made its messages clearer. Update its Zcash app to 3.12.0 or later.

## [3.23.0 (4116)] - 2026-12-08

### Added:

- We added Maya DEX for swaps from ZEC on Mainnet. When Maya and NEAR Intents both return a quote, we select the one that gives you more. You can switch providers before confirming.

### Changed:

- New shielded addresses no longer include a Sapling receiver, so they are shorter. Addresses you shared before keep working.
- We clarified price tolerance in Swap and Pay.

### Fixed:

- We fixed an issue that could bring back an older quote while a new swap or payment quote was loading.

## [3.22.1 (4025)] - 2026-12-16

### Changed:

- We updated Zodl for the upcoming Zcash network upgrade (NU8), so your wallet keeps working after it activates. Please install this update before the upgrade.
- This version doesn’t support Post Quantum (PQ) transparent addresses or funds yet. Support is coming in the next Zodl update.

## [3.22.0 (4021)] - 2026-11-30

### Changed:

- We updated Private connection to use several relays. It shows as active only when every relay is independently operated.

### Fixed:

- We now reject Zcash payment requests with more than one payment and show exact amounts for supported requests.
- We fixed sync progress during catch-up.
- We now verify voting round content, open only HTTPS links in polls, and keep voting working with Tor off when servers change.
- We fixed privacy issues when migrating funds.

## [3.21.2 (3921)] - 2026-11-26

### Changed:

- We made Home show more digits for balances below 0.001 ZEC.
- We hid amounts for failed transactions in Activity and made their icons easier to recognize.

### Fixed:

- We fixed CrossPay scanning for Bitcoin payment QR codes with uppercase addresses, including BTCPay Server invoices.
- We fixed a Slipstream sync issue that could show confirmed transactions as failed after you returned to the app.

## [3.21.1 (3903)] - 2026-11-19

### Added:

- We added a Max button to Send, Swap and CrossPay that fills in your full spendable balance, with fees already taken into account.
- We added payment request scanning to CrossPay. Scan a Bitcoin, Litecoin, Ethereum or Solana payment QR code and we fill in the address, asset and amount for you.


## [3.21.0 (3881)] - 2026-11-16

### Added:

- We added a Max button to Send, Swap and CrossPay that fills in your full spendable balance, with fees already taken into account.
- We added payment request scanning to CrossPay. Scan a Bitcoin, Litecoin, Ethereum or Solana payment QR code and we fill in the address, asset and amount for you.

## [3.20.0 (3807)] - 2026-11-09

### Added:

- We added a Private connection that uses OHTTP to keep your IP address hidden from Zcash servers.

### Changed:

- New wallets and wallets previously using Automatic server selection now use Private by default. Your chosen custom server stays unchanged.
- Choose a Server now offers Private, Public and Manual modes.

## [3.19.0 (3234)] - 2026-10-29

### Added:

- We added support for the Zcash network upgrade (NU7).

### Changed:

- Private migration pauses until the upgrade. If the upgrade stops a migration, we offer to migrate your remaining funds.

## [3.18.0 (3206)] - 2026-10-23

### Added:

- We added view-only accounts. Import a full viewing key by pasting it or scanning a QR code to follow an account's balance and activity without being able to spend from it.
- We added the option to rename a view-only account, change its color, or remove it from the app.

## [3.17.2 (3157)] - 2026-10-20

### Fixed:

- We've updated how Zodl verifies secure server connections in response to a recently disclosed, industry-wide security issue. We recommend updating to the latest version as soon as possible.

## [3.17.1 (3155)] - 2026-10-14

### Changed:

- We sped up the cryptography behind shielded transactions and syncing on 64-bit devices.

## [3.17.0 (3149)] - 2026-10-10

### Added:

- We added support for Ledger hardware wallets. Connect your Ledger to receive ZEC and to send it with approval on your device. You can choose which Ledger account to connect; one account can be connected at a time.

### Changed:

- We updated our cryptography library for faster performance.

## [3.16.0 (2958)] - 2026-10-07

### Added:

- We added gift cards. Go to More → Redeem Gift Card, scan the QR code or paste the link, and the ZEC goes straight into your wallet.
- You can also redeem gift cards created in other wallets.

## [3.15.0 (2852)] - 2026-09-28

### Added:

- We added viewing key export in Advanced Settings, with QR code and key text options.

### Changed:

- We updated Coinholder Polling to support the latest voting protocol.

## [3.14.0 (2738)] - 2026-09-16

### Added:

- We added support for coinholder polls with up to 50 questions.

### Changed:

- We made submitting your votes in coinholder polls faster.

## [3.13.0 (2705)] - 2026-09-15

### Added:

- We added Dash, Bitcoin Cash, ZEC on Solana, and ZEC on NEAR to Swap and CrossPay.
- We added all CoinMarketCap fiat currencies to Currency Conversion.

### Changed:

- We added a refund warning for Swap and CrossPay transactions under $300.
- We included Tor connection status in support emails.

### Fixed:

- We fixed backup reminders being hidden by migration or error banners.

## [3.11.0 (2653)] - 2026-09-08

### Added:

- We added an App Theme setting, including a pure black dark theme for OLED screens.

### Changed:

- We made automatic server switching steadier and more reliable.
- We made a range of security and privacy improvements.

### Fixed:

- We fixed an issue where you could be told you had insufficient funds when you had enough.
- We fixed an issue where the app could stay stuck loading after updating from an older version.

## [3.10.2 (2569)] - 2026-08-27

### Added:

- We added a pull-to-refresh option to Coinholder Polling, so you can manually check for new polls anytime.

### Changed:

- We made Coinholder Polling faster and more reliable over Tor: polls load quicker and vote submission no longer gets stuck on a slow server.
- We made Coinholder Polling more resilient to voting-service outages with backup configuration sources.

### Fixed:

- We fixed cases where Coinholder Polling could hang indefinitely when a voting server was unreachable.

## [3.10.1 (2512)] - 2026-08-25

### Added:

- We added a home screen banner and follow-up screen for a small amount of ZEC that can be left in Orchard after migrating to Ironwood, so you can choose whether to lock it or move it.

### Fixed:

- We fixed migrating with a Keystone wallet, so migrations are now split into signing rounds correctly.

## [3.10.0 (2475)] - 2026-08-20

### Added:

- We brought back Coinholder Polling, so you can take part in Zcash community polls from your wallet.

### Changed:

- We rebuilt polling to work with your Ironwood-migrated funds.
- We made poll loading more reliable during service outages.

### Fixed:

- We fixed errors that interrupted signing, and made preparing a Keystone signature much faster.

## [3.9.3 (2393)] - 2026-08-17

### Changed:

- We improved various UI elements around Ironwood migrations.
- We no longer request biometric authentication before a wallet exists.

### Fixed:

- We fixed an issue that prevented some wallets from detecting spendable funds after migration.
- We addressed issues affecting balances, transaction activity, migration, navigation, and stability on older Android devices.

## [3.9.2 (2370)] - 2026-08-10

### Changed:

- We made Keystone migration signing much faster.

### Fixed:

- We fixed migration UI issues.

## [3.9.1 (2361)] - 2026-08-08

### Fixed:

- We fixed a migration edge case and transaction history display issue.

## [3.9.0 (2339)] - 2026-08-08

### Added:

- We added Move to Ironwood, a guided migration that moves your Orchard funds into the new Ironwood shielded pool.
- We added two ways to migrate: a private option that splits your balance into smaller transfers sent automatically in the background over time, or an
  immediate single transfer.
- We added Tor protection, progress notifications, Keystone support, and a home screen banner for tracking your migration.

## [3.9.0 (2329)] - 2026-08-07

### Added:

- We added Move to Ironwood, a guided migration that moves your Orchard funds into the new Ironwood shielded pool.
- We added two ways to migrate: a private option that splits your balance into smaller transfers sent automatically in the background over time, or an
  immediate single transfer.
- We added Tor protection, progress notifications, Keystone support, and a home screen banner for tracking your migration.

## [3.8.1 (2027)] - 2026-07-30

### Fixed:

- Corrected several issues affecting how balances and transaction details were displayed. Your funds are safe, this only fixes how the wallet shows
  the values.

## [3.8.1 (2025)] - 2026-07-29

### Fixed:

- Corrected several issues affecting how balances and transaction details were displayed. Your funds are safe, this only fixes how the wallet shows
  the values.

## [3.8.0 (2023)] - 2026-07-27

### Added:

- We added support for Zcash's Ironwood network upgrade (NU6.3), keeping your wallet fully compatible with the latest network changes. Support for
  moving funds to the new Ironwood pool will arrive in a future update.
- Tap your balance on the home screen to see how your ZEC is split across Zcash pools, including the new Ironwood pool.

## [3.8.0 (2018)] - 2026-07-25

### Added:

- We added support for Zcash's Ironwood network upgrade (NU6.3), keeping your wallet fully compatible with the latest network changes. Support for
  moving funds to the new Ironwood pool will arrive in a future update.

## [3.7.2 (2009)] - 2026-07-11

### Changed:

- We refined our list of supported Swap/Pay assets, focusing on the ones users actually use.

## [3.7.1 (1992)] - 2026-06-29

### Fixed:

- We fixed an issue impacting BTC swaps and payments.

## [3.7.0 (1986)] - 2026-06-23

### Added:

- When your server selection is set to Automatic, we now broadcast your transactions across several servers at once, so they're more likely to send
  reliably. You can change this in Advanced Settings.

### Changed:

- We made a range of security and privacy improvements.

### Fixed:

- We fixed an issue with disconnecting a Keystone hardware wallet.
- We fixed a couple of transaction status display issues.

## [3.6.0 (1914)] - 2026-06-16

### Added:

- Until now, balances only displayed in US dollars. We added multi-currency support — pick your preferred fiat in Currency Conversion settings and on
  the Wallet Status Widget opt-in.

### Changed:

- New Automatic/Manual server selection improves reliability — Automatic keeps you on the best server. Users on custom servers stay on Manual.
- New wallets now sync from the chain tip instead of a bundled checkpoint, skipping the first-launch scan.

## [3.5.3 (1745)] - 2026-06-05

### Changed:

- Removed servers scheduled for decommissioning from the server list.

## [3.5.2 (1742)] - 2026-06-04

### Changed:

- Updated compatibility with the latest Zcash network changes. This update is required to ensure continued wallet functionality.
- We updated the default server.

## [3.5.1 (1741)] - 2026-06-02

### Changed:

- Updated compatibility with the latest Zcash network changes. This update is required to ensure continued wallet functionality.
- We updated the default server.

## [3.5.0 (1736)] - 2026-05-28

### Added:

- Coinholder Polling lets you vote on Zcash governance privately, right from your Zodl and Keystone wallets.

## [3.4.1 (1698)] - 2026-05-19

### Changed:

- We updated the copy on the shielding status widget.

### Fixed:

- We fixed a bug that prevented shielding when many small transparent inputs were involved.
- We fixed 'Send Again' pre-filling some fields incorrectly.
- We fixed the Currency Conversion prompt not appearing in the new-wallet and restore flows.

## [3.4.0 (1691)] - 2026-05-12

### Added:

- We added Wallet Birthday Height when connecting a Keystone.

### Changed:

- We refreshed the Restore flow copy.

### Fixed:

- Locale bugs that could truncate ZEC, block Send, or cause an oversend with a comma decimal separator.
- A bug where a shielded address could be reused as a swap refund address.
- A missing copy-confirmation toast on Receive.
- Tor sync turning off after a low-disk-space interrupt, plus other UX/UI fixes.

## [3.3.1 (1643)] - 2026-04-10

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.1 (1641)] - 2026-04-10

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.1 (1639)] - 2026-04-09

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.0 (1637)] - 2026-04-08

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.0 (1635)] - 2026-04-08

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.0 (1631)] - 2026-04-07

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.0 (1629)] - 2025-04-07

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.3.0 (1627)] - 2025-04-03

### Added:

- We added a feature for disconnecting a Keystone hardware wallet.

### Changed:

- We updated all dependencies.

### Fixed:

- We fixed a few UX/UI issues.

## [3.2.1 (1605)] - 2025-03-28

### Added:

- We fixed the Show/Hide feature and added it to Swap from ZEC.
- We added Wallet Status Widget prompt for Tor protection.

### Changed:

- We switched Swap from ZEC to use FLEX_INPUT to allow for undersent swaps to still be executed.
- We updated and unified UX/UI elements and behaviour across both platforms.

### Fixed:

- We fixed several issues with handling ZIP321 payment requests.

## [3.2.0 (1600)] - 2025-03-24

### Added:

- We fixed the Show/Hide feature and added it to Swap from ZEC.
- We added Wallet Status Widget prompt for Tor protection.

### Changed:

- We switched Swap from ZEC to use FLEX_INPUT to allow for undersent swaps to still be executed.
- We updated and unified UX/UI elements and behaviour across both platforms.

### Fixed:

- We fixed several issues with handling ZIP321 payment requests.

## [3.2.0 (1594)] - 2026-03-20

### Added:

- We fixed the Show/Hide feature and added it to Swap from ZEC.
- We added Wallet Status Widget prompt for Tor protection.

### Changed:

- We switched Swap from ZEC to use FLEX_INPUT to allow for undersent swaps to still be executed.
- We updated and unified UX/UI elements and behaviour across both platforms.

### Fixed:

- We fixed several issues with handling ZIP321 payment requests.

## [3.1.0 (1516)] - 2026-03-06

### Added:

- We built in-app mechanism for contacting support in case of Swap/Pay issues.
- We added a low slippage warning.
- We implemented handling for incomplete deposits.
- We also added more information to the Swap/Pay status flows.

### Changed:

- We updated default slippage to 2% for faster execution of swaps.
- We changed the default server.
- We also improved UX of the Swap to ZEC deposit screen.
- We made other UX/UI improvements.

### Fixed:

- We fixed a note commitment tree error.

## [3.1.0 (1514)] - 2026-03-06

### Added:

- We built in-app mechanism for contacting support in case of Swap/Pay issues.
- We added a low slippage warning.
- We implemented handling for incomplete deposits.
- We also added more information to the Swap/Pay status flows.

### Changed:

- We updated default slippage to 2% for faster execution of swaps.
- We changed the default server.
- We also improved UX of the Swap to ZEC deposit screen.
- We made other UX/UI improvements.

### Fixed:

- We fixed a note commitment tree error.

## [3.0.1 (1470)] - 2026-03-02

### Changed:

- Zashi -> Zodl branding update - we rebranded Zashi to Zodl, without impacting the user experience.
- We implemented Swap/Pay UX/UI improvements.

### Fixed:

- We fixed a range of bugs and user reported issues.

## [3.0.1 (1469)] - 2026-02-27

### Changed:

- Zashi -> Zodl branding update - we rebranded Zashi to Zodl, without impacting the user experience.
- We implemented Swap/Pay UX/UI improvements.

### Fixed:

- We fixed a range of bugs and user reported issues.

## [3.0.0 (1468)] - 2026-02-26

### Changed:

- Zashi -> Zodl branding update - we rebranded Zashi to Zodl, without impacting the user experience.
- We implemented Swap/Pay UX/UI improvements.

### Fixed:

- We fixed a range of bugs and user reported issues.

## [3.0.0 (1467)] - 2026-02-25

### Changed:

- Zashi -> Zodl branding update - we rebranded Zashi to Zodl, without impacting the user experience.
- We implemented Swap/Pay UX/UI improvements.

### Fixed:

- We fixed a range of bugs and user reported issues.

## [3.0.0 (1466)] - 2026-02-25

### Changed:

- Zashi -> Zodl branding update - we rebranded Zashi to Zodl, without impacting the user experience.
- We implemented Swap/Pay UX/UI improvements.

### Fixed:

- We fixed a range of bugs and user reported issues.

## [2.4.11 (1424)] - 2026-01-21

### Added:

- We updated icons for Swap/Pay assets and chains.

### Changed:

- We introduced a new Pending state for transaction flows which replaced our Error states.
- We made icon and copy updates.
- We improved our error handling.
- We moved Currency Conversion from Advanced Settings to More options.

### Fixed:

- We improved our error handling UI/UX.
- We improved Sapling parameters download experience.
- We fixed some user reported issues and crashes.

## [2.4.11 (1419)] - 2025-12-18

### Added:

- We updated icons for Swap/Pay assets and chains.

### Changed:

- We introduced a new Pending state for transaction flows which replaced our Error states.
- We made icon and copy updates.
- We improved our error handling.
- We moved Currency Conversion from Advanced Settings to More options.

### Fixed:

- We improved our error handling UI/UX.
- We improved Sapling parameters download experience.
- We fixed some user reported issues and crashes.

## [2.4.11 (1418)] - 2025-12-18

### Added:

- We updated icons for Swap/Pay assets and chains.

### Changed:

- We introduced a new Pending state for transaction flows which replaced our Error states.
- We made icon and copy updates.
- We improved our error handling.
- We moved Currency Conversion from Advanced Settings to More options.

### Fixed:

- We improved our error handling UI/UX.
- We improved Sapling parameters download experience.
- We fixed some user reported issues and crashes.

## [2.4.10 (1413)] - 2025-12-16

### Added:

- We updated icons for Swap/Pay assets and chains.

### Changed:

- We introduced a new Pending state for transaction flows which replaced our Error states.
- We made icon and copy updates.
- We improved our error handling.
- We moved Currency Conversion from Advanced Settings to More options.

### Fixed:

- We improved our error handling UI/UX.
- We improved Sapling parameters download experience.
- We fixed some user reported issues and crashes.

## [2.4.10 (1412)] - 2025-12-16

### Added:

- We updated icons for Swap/Pay assets and chains.

### Changed:

- We introduced a new Pending state for transaction flows which replaced our Error states.
- We made icon and copy updates.
- We improved our error handling.
- We moved Currency Conversion from Advanced Settings to More options.

### Fixed:

- We improved our error handling UI/UX.
- We improved Sapling parameters download experience.
- We fixed some user reported issues and crashes.

## [2.4.9 (1387)] - 2025-12-09

### Added:

- We added error handling improvements for the most frequent Zashi errors to help you understand and troubleshoot.
- We added an option to allow you to turn on Tor IP protection in the Restore flow.

### Changed:

- We added a Swap button leading directly to swaps.
- We improved Currency Conversion performance.
- We moved Pay with Flexa feature to More options.
- We removed Coinbase Onramp integration.
- We also improved Reset Zashi experience.

### Fixed:

- We caught and fixed a number of user-reported issues.
- We implemented a feature to allow you to fetch transaction data

## [2.4.9 (1386)] - 2025-12-04

### Added:

- We added error handling improvements for the most frequent Zashi errors to help you understand and troubleshoot.
- We added an option to allow you to turn on Tor IP protection in the Restore flow.

### Changed:

- We added a Swap button leading directly to swaps.
- We improved Currency Conversion performance.
- We moved Pay with Flexa feature to More options.
- We removed Coinbase Onramp integration.
- We also improved Reset Zashi experience.

### Fixed:

- We caught and fixed a number of user-reported issues.
- We implemented a feature to allow you to fetch transaction data

## [2.4.8 (1321)] - 2025-11-20

### Changed:

- We updated Swap and Pay features to use shielded addresses instead of transparent ones. Shields up!

### Fixed:

- We also fixed a few user reported issues.

## [2.4.8 (1319)] - 2025-11-14

### Changed:

- We updated Swap and Pay features to use shielded addresses instead of transparent ones. Shields up!

### Fixed:

- We also fixed a few user reported issues.

## [2.4.7 (1309)] - 2025-11-05

### Added:

- We added haptic feedback for important user actions.

### Changed:

- We added a new server to the Zashi server list.
- We increased the swap deadline to prevent early refunds.

### Fixed:

- We made a whole bunch of bug fixes, refactoring and UX/UI improvements.
- We implemented a mechanism for discovering failed TEX transaction funds.

## [2.4.6 (1279)] - 2025-10-27

### Fixed:

- We fixed an issue with swapping larger amounts that was resulting in an error. Swap away!

## [2.4.5 (1276)] - 2025-10-24

### Fixed:

- We fixed a balance and shielding issue impacting some users' wallets.

## [2.4.5 (1274)] - 2025-10-23

### Fixed:

- We fixed a balance and shielding issue impacting some users' wallets.

## [2.4.4 (1265)] - 2025-10-20

### Changed:

- We implemented auto-updating of swap payment statuses, no need to click into them to see them changed.
- We removed Keystone logo from QR code, nobody needs to know you got one.
- We addressed Google library size requirement

### Fixed:

- We fixed an issue with a forever pending incoming transaction.
- We fixed issue with false positive error for a TEX send.
- We fixed an issue with the app crashing during block height estimation.
- We also did a few more bug fixes.

## [2.4.3 (1250)] - 2025-10-13

### Fixed:

- Bug fixes
- UI/UX updates

## [2.4.2 (1248)] - 2025-10-07

### Changed:

- We removed lwd servers from the server list because they will stop being supported soon.

### Fixed:

- We fixed a few UI issues.

## [2.4.1 (1240)] - 2025-10-03

### Added:

- Swap to ZEC feature that you have been waiting for! Supported by Near Intents.
- Use Zashi to swap any supported cryptocurrency to Zcash.
- Deposit funds using any of your favorite wallets.
- Receive ZEC in Zashi and shield it.
- See incoming transactions faster with mempool detection.
- Get your change confirmed faster with 3 confirmations.
- More bugfixes and design updates

## [2.4.1 (1239)] - 2025-10-02

### Added:

- Swap to ZEC feature that you have been waiting for! Supported by Near Intents.
- Use Zashi to swap any supported cryptocurrency to Zcash.
- Deposit funds using any of your favorite wallets.
- Receive ZEC in Zashi and shield it.
- See incoming transactions faster with mempool detection.
- Get your change confirmed faster with 3 confirmations.
- More bugfixes and design updates

## [2.4.0 (1225)] - 2025-09-30

### Added:

- Swap to ZEC feature that you have been waiting for! Supported by Near Intents.
- Use Zashi to swap any supported cryptocurrency to Zcash.
- Deposit funds using any of your favorite wallets.
- Receive ZEC in Zashi and shield it.
- See incoming transactions faster with mempool detection.
- Get your change confirmed faster with 3 confirmations.

## [2.4.0 (1223)] - 2025-09-30

### Added:

- Swap to ZEC feature that you have been waiting for! Supported by Near Intents.
- Use Zashi to swap any supported cryptocurrency to Zcash.
- Deposit funds using any of your favorite wallets.
- Receive ZEC in Zashi and shield it.
- See incoming transactions faster with mempool detection.
- Get your change confirmed faster with 3 confirmations.

## [2.3.0 (1160)] - 2025-09-15

### Added:

- CrossPay with Near Intents
- Use shielded ZEC to make cross-chain payments with Zashi and Near Intents.
- Accessible via the new Pay button on the home screen.

## [2.3.0 (1159)] - 2025-09-15

### Added:

- CrossPay with Near Intents
- Use shielded ZEC to make cross-chain payments with Zashi and Near Intents.
- Accessible via the new Pay button on the home screen.

## [2.2.1 (1121)] - 2025-08-29

### Added:

- Swap ZEC with Zashi:
- Swap shielded ZEC to any supported cryptocurrency with the Near Intents integration.
- Zashi is a ZEC-only wallet, so you’ll need a valid wallet address for the asset you’re swapping to.

## [2.2.0 (1120)] - 2025-08-27

### Added:

- Swap ZEC with Zashi:
- Swap shielded ZEC to any supported cryptocurrency with the Near Intents integration.
- Zashi is a ZEC-only wallet, so you’ll need a valid wallet address for the asset you’re swapping to.

## [2.1.0 (999)] - 2025-08-06

### Added:

- Zashi’s built-in Tor client can now be used to:
- Submit ZEC transactions
- Fetch transaction data
- Connect to third-party APIs (e.g. NEAR, soon!)
- Fetch ZEC-USD exchange rates
- If Tor is available in your region, we strongly recommend enabling it in Advanced Settings.

### Changed:

- We added address explainers.
- We improved app startup startup time.
- We fixed bugs in ZIP 321 scanning, Send again flow, and other UI/UX issues.

## [2.1.0 (997)] - 2025-07-30

### Added:

- Zashi’s built-in Tor client can now be used to:
- Submit ZEC transactions
- Fetch transaction data
- Connect to third-party APIs (e.g. NEAR)
- Fetch ZEC-USD exchange rates
- If Tor is available in your region, we strongly recommend enabling it.
- Note: Currency Conversion now only works with Tor enabled.

### Changed:

- We added address explainers.
- We improved app startup startup time.
- We fixed bugs in ZIP 321 scanning, Send again flow, and other UI/UX issues.

## [2.1.0 (996)] - 2025-07-29

### Added:

- Zashi’s built-in Tor client can now be used to:
- Submit ZEC transactions
- Fetch transaction data
- Connect to third-party APIs (e.g. NEAR)
- Fetch ZEC-USD exchange rates
- If Tor is available in your region, we strongly recommend enabling it.
- Note: Currency Conversion now only works with Tor enabled.

### Changed:

- We added address explainers.
- We improved app startup startup time.
- We fixed bugs in ZIP 321 scanning, Send again flow, and other UI/UX issues.

## [2.0.5 (974)] - 2025-06-25

### Fixed:

- We have fixed a crash when Tor initialization fails

## [2.0.4 (973)] - 2025-06-16

### Added:

- We added a trigger to fetch fresh conversion rate when you navigate to the Send screen.

### Changed:

- We unified the behavior of group and decimal separators to prevent overspend.
- We updated our Send and Receive icons.
- We updated copy on the Receive screen.
- We updated the animation on the Sending screen.

### Fixed:

- We fixed the issue with fetching USD conversion rate and made it more reliable.

## [2.0.3 (965)] - 2025-05-19

### Changed:

- Zashi no longer includes transparent receivers in Unified Addresses.
- The Receive screen now displays a rotating, shielded-only UA which gets freshly generated each time you open the Receive screen.
- All transactions sent to your different rotating Shielded Addresses will remain part of one wallet balance under the same seed phrase.
- Wallets and exchanges that don’t support sending funds to shielded receivers will require transparent address.

## [2.0.2 (962)] - 2025-05-14

### Changed:

- When entering amount in USD, we floor the Zatoshi amount automatically to the nearest 5000 Zatoshi to prevent creating unspendable dust notes in
  your wallet.
- We updated primary & secondary button position to follow UX best practices.
- We updated Receive screen design.
- We updated the Send and Receive screen icons across the app based on your feedback.
- We improved copy in a few places.
- We also made a few other UI tweaks.

### Fixed:

- We made a few bug fixes.

## [2.0.1 (941)] - 2025-04-29

### Added:

- Zashi 2.0 is here!
- New Wallet Status Widget helps you navigate Zashi with ease and get more info upon tap.

### Changed:

- Redesigned Home Screen and streamlined app navigation.
- Balances redesigned into a new Spendable component on the Send screen.
- Revamped Restore flow.
- Create Wallet with a tap! New Wallet Backup flow moved to when your wallet receives first funds.
- Firebase Crashlytics are fully opt-in. Help us improve Zashi, or don’t, your choice.
- Scanning a ZIP 321 QR code now opens Zashi!

## [2.0.0 (934)] - 2025-04-25

### Added:

- Zashi 2.0 is here!
- New Wallet Status Widget helps you navigate Zashi with ease and get more info upon tap.

### Changed:

- Redesigned Home Screen and streamlined app navigation.
- Balances redesigned into a new Spendable component on the Send screen.
- Revamped Restore flow.
- Create Wallet with a tap! New Wallet Backup flow moved to when your wallet receives first funds.
- Firebase Crashlytics are fully opt-in. Help us improve Zashi, or don’t, your choice.
- Scanning a ZIP 321 QR code now opens Zashi!

## [1.5.2 (932)] - 2025-04-23

### Added:

- We added an option for Playstore users to opt out of sharing crash reports via Firebase Crashlytics. You can find this new setting in the Advanced
  Settings -> Crash Reporting.

## [1.5.2 (929)] - 2025-04-09

### Fixed

- 1.5 Bug Fix release!
- We fixed a migration issue impacting some users on 1.5 app version.
- We also removed the redundant Security Warning screen which was incorrectly informing the user about crash
  reporting not included in Zashi Android FOSS version.

## [1.5.2 (926)] - 2025-04-03

### Fixed:

- 1.5 Bug Fix release!
- We fixed a migration issue impacting some users on 1.5 app version.

## [1.5.1 (925)] - 2025-03-31

### Added:

- Transparent Funds Rescue - Zashi can now help you recover funds from fully transparent wallets like Ledger. We recommend importing your transparent
  hardware wallet recovery phrase into a Keystone hardware wallet and then pairing it with Zashi using the Keystone integration.

### Fixed:

- We fixed a long-standing note commitment tree issue that affected a small number of users. Zashi is now able to allow stuck funds to be spent.

## [1.5 (923)] - 2025-03-27

### Added:

- Transparent Funds Rescue - Zashi can now help you recover funds from fully transparent wallets like Ledger. We recommend importing your transparent
  hardware wallet recovery phrase into a Keystone hardware wallet and then pairing it with Zashi using the Keystone integration.

### Fixed:

- We fixed a long-standing note commitment tree issue that affected a small number of users. Zashi is now able to allow stuck funds to be spent.

## [1.4 (876)] - 2025-03-04

### Added

- Export your last year's transaction history with a new Export Tax File feature.
- Bookmark transactions, and add private notes.
- Filter for Received, Sent, Memos, Notes, and Bookmarked transactions.
- Download Zashi from F-Droid and GitHub.

### Changed

- Discover redesigned Transaction History!
- Access Keystone from the Integrations screen.
- Enjoy improved transaction signing experience.

### Fixed

- No more failures of Keystone Send, we fixed it.
- We also fixed the Tax File feature.

## [1.4 (873)] - 2025-03-03

### Added

- Export your last year's transaction history with a new Export Tax File feature.
- Bookmark transactions, and add private notes to them.
- Filter for Received, Sent, Memos, Notes, and Bookmarked transactions.
- Download Zashi Android from F-Droid and GitHub.

### Changed

- Discover completely redesigned Transaction History!
- Access Keystone from the Integrations screen.
- Enjoy improved transaction signing experience.

### Fixed

- No more failures of Keystone Send, we fixed the issue!

## [1.3.3 (839)] - 2025-01-23

### Changed

- We refactored the QR code image logic to work with the newer ZashiQr component.
- The colors of the QR code image on the SignTransaction screen are now the same for both color themes to improve
  scanning by the Keystone device.
- We improved the block synchronization progress logic to return an uncompleted percentage in case the Synchronizer
  is still in the SYNCING state.
- We updated the Keystone SDK to version 0.7.10, which brings a significant QR code scanning improvement.

### Fixed

- We fixed the logic for the Disconnected popup for cases when the app is backgrounded.
- We also resolved an issue with the app's navigation stack not getting cleared up after clicking on the View
  Transactions button.

## [1.3.2 (829)] - 2025-01-10

### Changed

- Zashi now displays the dark version of QR codes in the dark theme
- We improved the QR code scanner to respond faster
- We refactored the Send screens to work better for you

### Fixed

- And we also fixed the way how Zashi treats addresses within QR codes

## [1.3.1 (822)] - 2025-01-07

### Fixed

- We fixed a bug in the Coinbase Onramp feature which impacted users making purchases with their Coinbase account.
  We now pass a correct transparent address to Coinbase and your ZEC gets sent directly to your Zashi wallet instead
  of your Coinbase account.

## [1.3 (812)] - 2024-12-19

### Added

Zashi + Keystone Hardware Wallet integration is live!

- Connect your Keystone wallet with Zashi.
- Sign a transaction with your Keystone wallet.
- Includes both shielded and transparent ZEC support.

## [1.2.3 (799)] - 2024-11-26

### Added

- It is finally here! Flexa integration at your service!
- Pay with Flexa at supported merchants in the US, Canada, and El Salvador.
- It's waiting for you in Zashi Settings.

## [1.2.2 (789)] - 2024-11-18

### Added

- Hola! We taught Zashi to speak Spanish!
- We adopted SDK release 2.2.6 which should help speed up sending multiple transactions.
- We implemented encryption and remote storage for Address Book!
- We added device authentication to app launch.
- We added animated progress screen and new success and failure screens.

### Changed

- We made Settings and status screens pretty.
- Let us know how you like Zashi with the improved Send Feedback feature.

### Fixed

- We fixed the shield icon behaviour in Transaction History.

## [1.2.1 (760)] - 2024-10-22

### Added

- Tired of copy pasting addresses? We’ve added an Address Book feature!
- Introducing the “Request ZEC” feature: easily create a payment request and share it as a QR code!

### Changed

- The Receive tab got some love—we redesigned it based on your feedback.
- We tweaked the Send form.
- We updated the transaction history to simplify your experience.
- And that’s not all—the Scan UI has been redesigned, too.
- We also made many other minor UI/UX tweaks and fixes along the way. Enjoy!

## [1.2 (739)] - 2024-09-27

### Changed

- Adopted snapshot Zcash SDK version 2.2.5 which includes a fix for block synchronization issues caused by incorrect check of the block height
  component.

## [1.2 (735)] - 2024-09-20

### Added:

- All Zashi's error dialogs now have a Report button that prefills the error stack trace in a selected email client.

### Changed:

- The Message input field on the Send screen has been updated to provide a Return key on the software keyboard, and make auto-capitalization at the
  beginning of every sentence or a new line.

### Fixed:

- We fixed the Send Feedback feature and made it compatible with more e-mail clients.

## [1.2 (731)] - 2024-09-16

### Added

- We added an experimental feature which allows you to buy ZEC with Coinbase Onramp integration - find it in the Advanced Settings.
- No need to keep guessing which server performs best. We added a dynamic server switch, which identifies the best performing servers for you.
- We improved UX for unsent transactions. The SDK now checks whether there are any unsent transactions, and it attempts to resubmit such transactions.
- We also added support for Android 15.

### Changed

- We updated our Settings UI.

## [1.2 (729)] - 2024-09-13

### Added

- We added an experimental feature which allows you to buy ZEC with Coinbase Onramp integration - find it in the Advanced Settings.
- No need to keep guessing which server performs best. We added a dynamic server switch, which identifies the best performing servers for you.
- We improved UX for unsent transactions. The SDK now checks whether there are any unsent transactions, and it attempts to resubmit such transactions.
- We also added support for Android 15.

### Changed

- We updated our Settings UI.

## [1.1.7 (718)] - 2024-09-06

### Added

- We added ZEC/USD currency conversion to Zashi without compromising your IP address.
- You can now view your balances and type in transaction amounts in both USD and ZEC.

### Changed

- We adopted the latest Zcash SDK version 2.2.0, which brings the ZIP 320 TEX addresses support, currency conversion feature that fetches ZEC/USD
  exchange rate over Tor, and support for restoring the full history from transparent-only wallets.

### Fixed

- We re-enabled app screenshot testing after we moved away from the AppCompat components.

## [1.1.6 (712)] - 2024-09-04

### Added

- We added ZEC/USD currency conversion to Zashi without compromising your IP address.
- You can now view your balances and type in transaction amounts in both USD and ZEC.

### Changed

- We adopted the latest Zcash SDK version 2.2.0, which brings the ZIP 320 TEX addresses support, currency conversion feature that fetches ZEC/USD
  exchange rate over Tor, and support for restoring the full history from transparent-only wallets.

### Fixed

- We re-enabled app screenshot testing after we moved away from the AppCompat components.

## [1.1.5 (706)] - 2024-08-09

### Changed

- We adopted the latest Zcash SDK version 2.1.3, which significantly improves block synchronization speed.
- We also improved the logic for fetching transparent transactions.

## [1.1.4 (700)] - 2024-07-23

### Added

- We added What’s New information to the About screen.
- We secured copying sensitive information into a device clipboard by masking it from the system visual confirmation.

### Changed

- We added a screen with syncing tips for successful Restore.
- We updated UI of the About screen.

### Fixed

- We fixed QR code scanning speed and reliability.
- We fixed UI on the Feedback screen, so the Send button is not hidden by keyboard anymore.
- We also improved handling of Android configuration changes.
