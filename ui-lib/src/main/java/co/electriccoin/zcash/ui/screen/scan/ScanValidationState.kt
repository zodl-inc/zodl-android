package co.electriccoin.zcash.ui.screen.scan

enum class ScanValidationState {
    NONE,
    INVALID,
    INVALID_IMAGE,
    SEVERAL_CODES_FOUND,
    MULTIPLE_PAYMENTS,
    VALID
}
