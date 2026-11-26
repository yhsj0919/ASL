package dev.alr.avf

import android.content.Context
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** OEM SystemApi access stays inside this module. */
internal object AvfApi {
    private const val PACKAGE = "android.system.virtualmachine"

    fun enableAccess() {
        check(HiddenApiBypass.addHiddenApiExemptions("Landroid/system/virtualmachine/")) {
            "AVF system API access was rejected"
        }
    }

    fun type(name: String): Class<*> = Class.forName("$PACKAGE.$name")

    fun manager(context: Context): Any =
        Context::class.java.getMethod("getSystemService", Class::class.java)
            .invoke(context, type("VirtualMachineManager"))
            ?: error("VirtualMachineManager service is unavailable")

    fun call(target: Any, name: String, vararg args: Pair<Class<*>, Any?>): Any? =
        target.javaClass.getMethod(name, *args.map { it.first }.toTypedArray())
            .invoke(target, *args.map { it.second }.toTypedArray())

    fun customBuilder(): Any = type("VirtualMachineCustomImageConfig\$Builder")
        .getConstructor().newInstance()

    fun enableNetwork(builder: Any) {
        val method = builder.javaClass.methods.firstOrNull {
            it.name in listOf("useNetwork", "setNetworkSupported") &&
                it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
        } ?: error("当前 AVF 固件未提供虚拟机网络接口")
        method.invoke(builder, true)
    }

    fun configBuilder(context: Context): Any = type("VirtualMachineConfig\$Builder")
        .getConstructor(Context::class.java).newInstance(context)
}
