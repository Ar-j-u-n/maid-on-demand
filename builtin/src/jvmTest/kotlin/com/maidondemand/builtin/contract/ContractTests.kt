package com.maidondemand.builtin.contract

import org.junit.Assume.assumeTrue

/** [BackendContract] against the built-in backend: always, in `./gradlew unitTests`. */
class BuiltInContractTest : BackendContract() {
    override fun connect(): Connection = builtInConnection()
}

/**
 * [BackendContract] against a running maid-booking server, named by the environment variable [SERVER_VARIABLE]
 * (`MAID_CONTRACT_SERVER=http://localhost:18081`). Without it every scenario is reported as skipped, saying why.
 * `scripts/contract-test.sh` builds and starts a server, runs these and stops it.
 */
class ServerContractTest : BackendContract() {
    override fun connect(): Connection {
        val url = System.getenv(SERVER_VARIABLE)?.takeIf { it.isNotBlank() }
        assumeTrue("set $SERVER_VARIABLE to a running maid-booking server (scripts/contract-test.sh does) to run this", url != null)
        return serverConnection(url!!)
    }

    private companion object {
        const val SERVER_VARIABLE = "MAID_CONTRACT_SERVER"
    }
}
