package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.fixture.WalletAddressFixture
import co.electriccoin.zcash.ui.common.model.NetworkDimension
import co.electriccoin.zcash.ui.common.model.VersionInfo
import org.zecdev.zip321.parser.ParserContext

/**
 * Public test addresses of the network of the build variant under test, which is the network
 * [ProposalDataSourceImpl] parses ZIP-321 requests for. The testnet ones are those of the SDK's `WalletFixture` and,
 * for the unified address, of its `TransparentTest`.
 */
@Suppress("MaxLineLength", "ktlint:standard:max-line-length")
internal object ProposalDataSourceTestAddresses {
    private const val TESTNET_UNIFIED =
        "utest10prpna6ydq6042q7t9qqr66qg9xhj8gn7aesrxnxelp7sqh5lc56w9qzl4pydhjvt9v34cxp5krdracecwg3dpkvgv8fttvz4hcql2m35se6u2n8h9p86xc7c6wm8fj7p4r3kq0mvvl4g650s6xdkhkg9yhtnnne4vy9k3hw27m0y6ctlmgkeadvn38v6wp9fpdwwhwrgn52z8fp6pc"

    val parserContext: ParserContext
    val unified: String
    val transparent: String
    val vault: String
    val mayaUnified: String

    init {
        when (VersionInfo.NETWORK_DIMENSION) {
            NetworkDimension.MAINNET -> {
                parserContext = ParserContext.MAINNET
                unified = WalletAddressFixture.UNIFIED_ADDRESS_STRING
                transparent = "t1gXqfSSQt6WfpwyuCU3Wi7sSVZ66DYQ3Po"
                vault = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"
                mayaUnified =
                    "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vnr90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"
            }

            NetworkDimension.TESTNET -> {
                parserContext = ParserContext.TESTNET
                unified = TESTNET_UNIFIED
                transparent = "tmCxJG72RWN66xwPtNgu4iKHpyysGrc7rEg"
                vault = "tmP3uLtGx5GPddkq8a6ddmXhqJJ3vy6tpTE"
                mayaUnified = TESTNET_UNIFIED
            }
        }
    }
}
