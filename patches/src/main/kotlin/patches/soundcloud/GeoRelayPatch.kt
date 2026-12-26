package patches.soundcloud

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.TryBlock
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.w3c.dom.Element
import patches.shared.uniqueMatch
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private const val ROOT = "Lcom/soundcloud/android/"
private const val OKHTTP_CLIENT = "Lokhttp3/OkHttpClient;"
private const val OKHTTP_BUILDER = "Lokhttp3/OkHttpClient\$Builder;"
private const val MENU_ITEM = "${ROOT}features/bottomsheet/track/TrackMenuItem;"
private const val ANCHOR_ITEM = "${ROOT}features/bottomsheet/track/TrackMenuItem\$AddToPlaylist;"
private const val GEO_ITEM = "Lnl/johninnl/soundcloud/GeoRelayMenuItem;"
private const val ENTRY = "Lnl/johninnl/soundcloud/GeoRelayEntry;"
private const val RELAY = "Lnl/johninnl/soundcloud/GeoRelay;"
private const val SETTINGS_ACTIVITY = "nl.johninnl.soundcloud.GeoRelaySettingsActivity"
private const val TILE_SERVICE = "nl.johninnl.soundcloud.GeoRelayTileService"
private const val OBJECT = "Ljava/lang/Object;"
private const val COLLECTION = "Ljava/util/Collection;"
private const val KOTLIN_COLLECTIONS = "Lkotlin/collections/CollectionsKt;"
private const val STRING_NAME = "morphe_geo_relay_title"
private const val ICON_NAME = "morphe_geo_relay_icon"
private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

private val GEO_RELAY_ICON_XML = """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24"
    android:tint="?android:attr/textColorPrimary">
    <path
        android:pathData="M12,2.5a9.5,9.5 0,1 1,0 19a9.5,9.5 0,1 1,0 -19z"
        android:strokeWidth="1.6"
        android:strokeColor="#FFFFFFFF" />
    <path
        android:pathData="M2.5,12h19"
        android:strokeWidth="1.6"
        android:strokeColor="#FFFFFFFF" />
    <path
        android:pathData="M12,2.5c3,3 4.4,6.2 4.4,9.5s-1.4,6.5 -4.4,9.5c-3,-3 -4.4,-6.2 -4.4,-9.5s1.4,-6.5 4.4,-9.5z"
        android:strokeWidth="1.6"
        android:strokeColor="#FFFFFFFF" />
</vector>
"""

private var applicationClass: String? = null

context(context: BytecodePatchContext)
private fun exact(owner: String, name: String, result: String, vararg parameters: String) =
    Fingerprint(definingClass = "$ROOT$owner;", name = name, returnType = result,
        parameters = parameters.toList()).uniqueMatch().method

private fun findScratchRegister4Bit(
    instructions: List<Instruction>,
    registerCount: Int,
    accessFlags: Int,
    tryBlocks: List<TryBlock<*>>,
    startIndex: Int,
    excluded: Set<Int>,
): Int? {
    val paramRegs = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    val localsCount = registerCount - paramRegs
    val maxCandidate = minOf(16, localsCount)
    if (maxCandidate <= 0) return null

    val indexByAddress = HashMap<Int, Int>(instructions.size)
    val addressByIndex = IntArray(instructions.size)
    var addr = 0
    for (i in instructions.indices) {
        addressByIndex[i] = addr
        indexByAddress[addr] = i
        addr += instructions[i].codeUnits
    }

    val nonFallthroughOpcodes = setOf(
        Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT,
        Opcode.THROW, Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32,
    )
    val oneRegPureWriteOpcodes = setOf(
        Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16,
        Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE, Opcode.CONST_WIDE_HIGH16,
        Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO, Opcode.CONST_CLASS,
        Opcode.NEW_INSTANCE,
        Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_WIDE, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_EXCEPTION,
        Opcode.SGET, Opcode.SGET_WIDE, Opcode.SGET_OBJECT,
        Opcode.SGET_BOOLEAN, Opcode.SGET_BYTE, Opcode.SGET_CHAR, Opcode.SGET_SHORT,
    )
    val twoRegPureWriteOpcodes = setOf(
        Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
        Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16,
        Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
        Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT,
        Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
        Opcode.INSTANCE_OF, Opcode.ARRAY_LENGTH, Opcode.NEW_ARRAY,
    )

    fun isWideOpcode(opcode: Opcode): Boolean =
        opcode.name.contains("_WIDE") ||
            opcode == Opcode.CMP_LONG ||
            opcode == Opcode.CMPG_DOUBLE ||
            opcode == Opcode.CMPL_DOUBLE

    fun addReg(set: MutableSet<Int>, reg: Int, wide: Boolean) {
        set.add(reg)
        if (wide) set.add(reg + 1)
    }

    fun readsRegister(insn: Instruction, target: Int): Boolean {
        val read = HashSet<Int>()
        val wide = isWideOpcode(insn.opcode)
        when (insn) {
            is FiveRegisterInstruction -> {
                val count = insn.registerCount
                if (count >= 1) read.add(insn.registerC)
                if (count >= 2) read.add(insn.registerD)
                if (count >= 3) read.add(insn.registerE)
                if (count >= 4) read.add(insn.registerF)
                if (count >= 5) read.add(insn.registerG)
            }
            is RegisterRangeInstruction -> {
                for (r in insn.startRegister until insn.startRegister + insn.registerCount) {
                    read.add(r)
                }
            }
            is ThreeRegisterInstruction -> {
                if (insn.opcode.name.startsWith("APUT")) addReg(read, insn.registerA, wide)
                addReg(read, insn.registerB, wide)
                addReg(read, insn.registerC, wide)
            }
            is TwoRegisterInstruction -> {
                if (insn.opcode !in twoRegPureWriteOpcodes) {
                    addReg(read, insn.registerA, wide)
                }
                addReg(read, insn.registerB, wide)
            }
            is OneRegisterInstruction -> {
                if (insn.opcode !in oneRegPureWriteOpcodes) {
                    addReg(read, insn.registerA, wide)
                }
            }
        }
        return target in read
    }

    fun writesRegister(insn: Instruction, target: Int): Boolean {
        val wide = isWideOpcode(insn.opcode)
        val written = when {
            insn is OneRegisterInstruction && insn.opcode in oneRegPureWriteOpcodes -> insn.registerA
            insn is TwoRegisterInstruction && insn.opcode in twoRegPureWriteOpcodes -> insn.registerA
            else -> return false
        }
        return target == written || (wide && target == written + 1)
    }

    fun successorsOf(idx: Int): List<Int> {
        val insn = instructions[idx]
        val result = ArrayList<Int>(4)
        if (insn.opcode !in nonFallthroughOpcodes && idx + 1 < instructions.size) {
            result.add(idx + 1)
        }
        val curAddr = addressByIndex[idx]
        if (insn is OffsetInstruction) {
            val targetIdx = indexByAddress[curAddr + insn.codeOffset]
            if (targetIdx != null) {
                if (insn.opcode == Opcode.PACKED_SWITCH || insn.opcode == Opcode.SPARSE_SWITCH) {
                    val payload = instructions[targetIdx] as? SwitchPayload
                    payload?.switchElements?.forEach { elem ->
                        indexByAddress[curAddr + elem.offset]?.let(result::add)
                    }
                } else {
                    result.add(targetIdx)
                }
            }
        }
        for (tb in tryBlocks) {
            if (curAddr >= tb.startCodeAddress && curAddr < tb.startCodeAddress + tb.codeUnitCount) {
                for (eh in tb.exceptionHandlers) {
                    indexByAddress[eh.handlerCodeAddress]?.let(result::add)
                }
            }
        }
        return result
    }

    for (candidate in (maxCandidate - 1) downTo 0) {
        if (candidate in excluded) continue
        val visited = BooleanArray(instructions.size)
        val stack = ArrayDeque<Int>()
        stack.addLast(startIndex)
        var safe = true
        while (stack.isNotEmpty()) {
            val idx = stack.removeLast()
            if (visited[idx]) continue
            visited[idx] = true
            val insn = instructions[idx]
            if (readsRegister(insn, candidate)) {
                safe = false
                break
            }
            if (writesRegister(insn, candidate)) {
                continue
            }
            for (next in successorsOf(idx)) {
                if (!visited[next]) stack.addLast(next)
            }
        }
        if (safe) return candidate
    }
    return null
}

private fun applicationClassOf(manifestFile: File): String? {
    val ns = ANDROID_NS
    val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(manifestFile)
    val pkg = manifest.documentElement.getAttribute("package")
    val applications = manifest.getElementsByTagName("application")
    if (applications.length == 0) return null
    val name = (applications.item(0) as? Element)?.getAttributeNS(ns, "name").orEmpty()
    return when {
        name.isEmpty() -> null
        name.startsWith(".") -> pkg + name
        '.' !in name -> "$pkg.$name"
        else -> name
    }
}

private fun hasManifestChild(application: Element, tag: String, className: String): Boolean {
    val children = application.childNodes
    for (i in 0 until children.length) {
        val child = children.item(i) as? Element ?: continue
        if (child.tagName == tag && child.getAttributeNS(ANDROID_NS, "name") == className) return true
    }
    return false
}

internal val geoRelayResourcePatch = resourcePatch {
    dependsOn(originalInput)
    execute {
        if (!get("res/values/strings.xml").isFile)
            throw PatchException("SoundCloud res/values/strings.xml not found")
        document("res/values/strings.xml").use { doc ->
            val strings = doc.getElementsByTagName("string")
            var present = false
            for (i in 0 until strings.length) {
                val element = strings.item(i) as? Element ?: continue
                if (element.getAttribute("name") == STRING_NAME) {
                    present = true
                    break
                }
            }
            if (!present) {
                val element = doc.createElement("string")
                element.setAttribute("name", STRING_NAME)
                element.textContent = "Regional relay"
                doc.documentElement.appendChild(element)
            }
        }
        val icon = get("res/drawable/$ICON_NAME.xml", false)
        icon.parentFile.mkdirs()
        icon.writeText(GEO_RELAY_ICON_XML)

        document("AndroidManifest.xml").use { doc ->
            val application = doc.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("SoundCloud <application> not found in AndroidManifest.xml")

            if (!hasManifestChild(application, "activity", SETTINGS_ACTIVITY)) {
                val activity = doc.createElement("activity")
                activity.setAttributeNS(ANDROID_NS, "android:name", SETTINGS_ACTIVITY)
                activity.setAttributeNS(ANDROID_NS, "android:exported", "false")
                activity.setAttributeNS(ANDROID_NS, "android:theme", "@android:style/Theme.Translucent.NoTitleBar")
                activity.setAttributeNS(ANDROID_NS, "android:excludeFromRecents", "true")
                activity.setAttributeNS(ANDROID_NS, "android:launchMode", "singleTop")
                application.appendChild(activity)
            }

            if (!hasManifestChild(application, "service", TILE_SERVICE)) {
                val service = doc.createElement("service")
                service.setAttributeNS(ANDROID_NS, "android:name", TILE_SERVICE)
                service.setAttributeNS(ANDROID_NS, "android:label", "@string/$STRING_NAME")
                service.setAttributeNS(ANDROID_NS, "android:icon", "@drawable/$ICON_NAME")
                service.setAttributeNS(ANDROID_NS, "android:permission", "android.permission.BIND_QUICK_SETTINGS_TILE")
                service.setAttributeNS(ANDROID_NS, "android:exported", "true")
                val filter = doc.createElement("intent-filter")
                val action = doc.createElement("action")
                action.setAttributeNS(ANDROID_NS, "android:name", "android.service.quicksettings.action.QS_TILE")
                filter.appendChild(action)
                service.appendChild(filter)
                application.appendChild(service)
            }
        }
        applicationClass = applicationClassOf(get("AndroidManifest.xml"))
    }
}

@Suppress("unused")
val geoRelayPatch = bytecodePatch(
    name = "Bypass regional restrictions",
    description = "Relays only geo-blocked SoundCloud API and media requests through your own Cloudflare Worker so tracks blocked in your region can play, while normal traffic stays direct. Requires deploying the relay Worker and configuring its URL in the in-app settings. Includes an easy ON/OFF switch and Quick Settings tile.",
    default = false,
) {
    compatibleWith(soundcloud)
    category(PLAYBACK)
    dependsOn(originalInput, geoRelayResourcePatch)
    extendWith("extensions/soundcloud.mpe")

    execute {
        // 1. Application lifecycle: remember context + resolve resource ids.
        val appName = applicationClass
            ?: throw PatchException("SoundCloud <application android:name> not found in AndroidManifest.xml")
        Fingerprint(
            definingClass = "L${appName.replace('.', '/')};",
            name = "onCreate",
            returnType = "V",
            parameters = listOf(),
        ).uniqueMatch().method.addInstructions(
            0,
            "invoke-static {p0}, $ENTRY->attachApplication(Landroid/app/Application;)V",
        )

        // 2. Every OkHttpClient is built through new OkHttpClient(builder) in this build.
        // Injecting the interceptor before the constructor copies the builder fields covers
        // API, GraphQL, ExoPlayer media, image and download clients.
        val okHttpDef = mutableClassDefBy(OKHTTP_CLIENT)
        val builderCtor = okHttpDef.methods.singleOrNull {
            it.name == "<init>" &&
                !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.implementation != null &&
                it.parameterTypes.map(CharSequence::toString) == listOf(OKHTTP_BUILDER)
        } ?: throw PatchException("OkHttpClient(Builder) constructor not found")
        builderCtor.addInstructions(
            0,
            "invoke-static {p1}, $RELAY->applyBuilder(Ljava/lang/Object;)V",
        )

        // 3. Insert the "Regional relay" item above AddToPlaylist in the track bottom sheet.
        val mapper = exact("features/bottomsheet/track/TrackBottomSheetDataMapper\$from\$1\$3",
            "a", OBJECT, OBJECT, OBJECT, OBJECT, OBJECT, OBJECT)
        val list = mapper.instructions.toList()
        val anchorIndex = list.withIndex().filter { (_, instruction) ->
            instruction.opcode == Opcode.NEW_INSTANCE &&
                ((instruction as ReferenceInstruction).reference as? TypeReference)?.type == ANCHOR_ITEM
        }.map { it.index }.singleOrNull()
            ?: throw PatchException("SoundCloud track menu anchor item creation changed")

        val freeRegister = (list[anchorIndex] as OneRegisterInstruction).registerA

        var addCallIndex = -1
        for (i in anchorIndex + 1..minOf(anchorIndex + 12, list.lastIndex)) {
            val candidate = list[i]
            val ref = (candidate as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (candidate.opcode == Opcode.INVOKE_STATIC && ref.definingClass == KOTLIN_COLLECTIONS &&
                ref.parameterTypes.map { it.toString() } == listOf(OBJECT, COLLECTION) &&
                candidate is FiveRegisterInstruction && candidate.registerC == freeRegister) {
                addCallIndex = i
                break
            }
        }
        if (addCallIndex < 0) throw PatchException("SoundCloud track menu anchor 'add item' call not found")
        val addCall = list[addCallIndex] as FiveRegisterInstruction
        val addRef = (addCall as ReferenceInstruction).reference as MethodReference
        val listRegister = addCall.registerD
        val moveResult = list.getOrNull(addCallIndex + 1)
        if (moveResult == null || moveResult.opcode != Opcode.MOVE_RESULT_OBJECT ||
            (moveResult as OneRegisterInstruction).registerA != listRegister)
            throw PatchException("SoundCloud track menu list register changed")
        if (listRegister > 15 || freeRegister > 15)
            throw PatchException("SoundCloud track menu registers are out of 4-bit range")

        val addSmali = "${addRef.definingClass}->${addRef.name}" +
            "(${addRef.parameterTypes.joinToString("")})${addRef.returnType}"
        mapper.addInstructions(
            anchorIndex,
            """
                new-instance v$freeRegister, $GEO_ITEM
                invoke-direct {v$freeRegister}, $GEO_ITEM-><init>()V
                invoke-static {v$freeRegister, v$listRegister}, $addSmali
                move-result-object v$listRegister
            """,
        )

        // 4. Click handling for the injected menu item.
        val hapticType = "Landroidx/compose/ui/hapticfeedback/HapticFeedback;"
        val fragmentType = "${ROOT}features/bottomsheet/track/TrackBottomSheetFragment;"

        fun castType(instruction: Instruction): String? {
            if (instruction.opcode != Opcode.CHECK_CAST) return null
            return ((instruction as? ReferenceInstruction)?.reference as? TypeReference)?.type
        }

        val matches = mutableListOf<Pair<String, Int>>()
        classDefForEach { classDef ->
            for (method in classDef.methods) {
                if (method.name != "invoke" ||
                    method.parameterTypes.isNotEmpty() ||
                    method.returnType != OBJECT
                ) continue
                val insns = method.implementation?.instructions?.toList() ?: continue
                for (i in 0 until insns.size - 4) {
                    if (castType(insns[i]) == MENU_ITEM &&
                        insns[i + 1].opcode == Opcode.IGET_OBJECT &&
                        castType(insns[i + 2]) == hapticType &&
                        insns[i + 3].opcode == Opcode.IGET_OBJECT &&
                        castType(insns[i + 4]) == fragmentType
                    ) {
                        matches.add(classDef.type to i)
                    }
                }
            }
        }

        val (clickClassType, menuCastIndex) = matches.singleOrNull()
            ?: throw PatchException(
                "Track menu handler branch not found or ambiguous (${matches.size} matches)"
            )

        val clickClass = mutableClassDefBy(clickClassType)
        val handler = clickClass.methods.singleOrNull {
            it.name == "invoke" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == OBJECT
        } ?: throw PatchException(
            "SoundCloud menu lambda $clickClassType->invoke()Ljava/lang/Object; not found"
        )

        val instructions = handler.instructions.toList()
        val fragmentCastIndex = menuCastIndex + 4

        if (fragmentCastIndex + 1 >= instructions.size)
            throw PatchException("Unexpected end of $clickClassType->invoke()")

        val itemRegister = (instructions[menuCastIndex] as OneRegisterInstruction).registerA
        val hapticRegister = (instructions[menuCastIndex + 2] as OneRegisterInstruction).registerA
        val fragmentRegister = (instructions[fragmentCastIndex] as OneRegisterInstruction).registerA
        if (itemRegister > 15 || fragmentRegister > 15)
            throw PatchException("SoundCloud menu handler registers are out of 4-bit range")

        val impl = handler.implementation
            ?: throw PatchException("Missing implementation in $clickClassType->invoke()")
        val scratchRegister = findScratchRegister4Bit(
            instructions = instructions,
            registerCount = impl.registerCount,
            accessFlags = handler.accessFlags,
            tryBlocks = impl.tryBlocks,
            startIndex = fragmentCastIndex + 1,
            excluded = setOf(itemRegister, hapticRegister, fragmentRegister),
        ) ?: throw PatchException("No free 4-bit register found in $clickClassType->invoke()")

        val unitField = instructions.firstNotNullOfOrNull { instruction ->
            if (instruction.opcode == Opcode.SGET_OBJECT) {
                val ref = (instruction as? ReferenceInstruction)?.reference as? FieldReference
                if (ref?.definingClass == "Lkotlin/Unit;" && ref.type == "Lkotlin/Unit;") {
                    "${ref.definingClass}->${ref.name}:${ref.type}"
                } else null
            } else null
        } ?: "Lkotlin/Unit;->a:Lkotlin/Unit;"

        handler.addInstructionsWithLabels(
            fragmentCastIndex + 1,
            """
                instance-of v$scratchRegister, v$itemRegister, $GEO_ITEM
                if-eqz v$scratchRegister, :morphe_not_geo_relay
                invoke-static {}, $ENTRY->open()V
                invoke-virtual {v$fragmentRegister}, Lcom/google/android/material/bottomsheet/BottomSheetDialogFragment;->dismissAllowingStateLoss()V
                sget-object v$scratchRegister, $unitField
                return-object v$scratchRegister
            """,
            ExternalLabel(
                "morphe_not_geo_relay",
                handler.getInstruction(fragmentCastIndex + 1),
            ),
        )
    }
}
