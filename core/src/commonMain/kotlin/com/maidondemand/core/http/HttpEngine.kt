package com.maidondemand.core.http

import io.ktor.client.engine.HttpClientEngine

/** The platform's HTTP stack: OkHttp on Android and the JVM, NSURLSession (Darwin) on iOS. */
internal expect fun defaultHttpEngine(): HttpClientEngine
