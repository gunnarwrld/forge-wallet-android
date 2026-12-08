# Retrofit calls LedgerApi by reflection, and reads the HTTP annotations on each method.
# Without these, R8 removes the interface and the idempotency header never leaves the device.
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

-keep interface dev.ledgerforge.wallet.core.network.LedgerApi { *; }

# kotlinx.serialization looks up Companion.serializer() and the generated $$serializer at runtime.
# These are the rules shipped with kotlinx.serialization, limited to @Serializable types.
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    static ** Companion;
}

-if @kotlinx.serialization.internal.NamedCompanion class *
-keepclassmembers class * {
    static <1> *;
}

-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

-keepclassmembers public class **$$serializer {
    private ** descriptor;
}

-dontnote kotlinx.serialization.**
-dontwarn kotlinx.serialization.internal.ClassValueReferences

# The ledger models themselves. The rules above keep their serializers only while the class stays.
-keep class dev.ledgerforge.wallet.core.network.TransferRequestDto { *; }
-keep class dev.ledgerforge.wallet.core.network.TransferReceiptDto { *; }
-keep class dev.ledgerforge.wallet.core.network.CreateAccountRequestDto { *; }
-keep class dev.ledgerforge.wallet.core.network.AccountDto { *; }
-keep class dev.ledgerforge.wallet.core.network.StatementLineDto { *; }
-keep class dev.ledgerforge.wallet.core.network.ProblemDto { *; }
