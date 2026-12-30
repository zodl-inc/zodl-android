<!-- TODO[#1074]: Check and update manual test guides --> 
<!-- TODO [#1074]: https://github.com/Electric-Coin-Company/zashi-android/issues/1074 -->

# Testing screens with secure flag
1. install the app
1. go to screens with seed phrase:
   1. onboarding -> "Your Secret Recovery Phrase"
   1. onboarding -> "Verify Your Backup"
   1. onboarding -> "Import an Existing Wallet"   
   1. settings -> "Backup wallet" 
1. make screenshot
1. verify that the screenshot is "blacked out"

# Testing that password managers are kept out
Use the recovery phrase and the full viewing key of a throwaway wallet that never holds funds. Made-up ones are not
enough, because Zodl does not go on to the next screen with an invalid phrase or key. Repeat with more than one password
manager (e.g. Proton Pass and Google Password Manager) and on more than one Android version, because each decides on its
own what to offer.
1. install the app and a password manager, and choose the password manager as the autofill service in the system settings
1. go to the screens where a secret is typed:
   1. onboarding -> "Restore Existing Wallet" -> the recovery phrase
   1. account switcher -> "Add Wallet" -> "Import full viewing key"
   1. "Redeem Gift Card" -> "Paste link" (without a gift card to spare, skip the step that continues to the next screen)
1. on each of them:
   1. tap a field and verify that the password manager suggests nothing
   1. long-press a field, choose "Autofill" if the menu shows it, and verify that nothing is offered
   1. type into the fields, leave the screen by going back, and verify that nothing offers to save what was typed
   1. type into the fields again, continue to the next screen, and verify the same
1. go to screens that take no secret, e.g. Send, and a bottom sheet with a field, and verify that the password manager
   suggests nothing there either and that typing and pasting work as before
