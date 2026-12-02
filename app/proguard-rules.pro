# R8 rules for the release build. Room, Hilt, OkHttp, Compose and kotlinx.serialization ship
# their own consumer rules; these cover what is specific to this app.

# kotlinx.serialization: the app's @Serializable classes (the Navigation 3 route keys, which the
# back stack saves and restores through their serializers, TransactionFilter inside
# TransactionsRoute, and the GitHub release JSON) keep their generated serializers and the
# Companion/INSTANCE on which serializer() is looked up at runtime.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keep,includedescriptorclasses class pt.walintel.**$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class pt.walintel.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class pt.walintel.** { *; }
-keep class pt.walintel.data.YearMonthSerializer { *; }
