package com.maidondemand.core.http

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.js.Js

internal actual fun defaultHttpEngine(): HttpClientEngine = Js.create()
