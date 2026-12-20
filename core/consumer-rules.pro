# R8 keep rules that core brings to every app that uses it (applied to the apps' release builds).
# kotlinx.serialization, Ktor, OkHttp and coroutines ship their own rules; only what they miss is here.

# kotlinx-datetime names java.time.zone.ZoneRulesProvider (a JDK class Android doesn't have) in JvmTimeZone.toString(),
# a path the apps never take; the debug builds carry the same reference. Without this R8 stops at the missing class.
-dontwarn java.time.zone.ZoneRulesProvider
