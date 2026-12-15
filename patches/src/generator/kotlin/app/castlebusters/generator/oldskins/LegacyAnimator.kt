package app.castlebusters.generator.oldskins

import app.castlebusters.generator.unity.list
import app.castlebusters.generator.unity.map
import app.castlebusters.generator.unity.pathId
import app.castlebusters.generator.unity.pptr
import java.util.zip.CRC32

/*
 * The animator the old designs play. 1.16.2 drove its unit controller with parameters later
 * versions no longer set (a state index and a change trigger), so the game's own unit controller
 * is rebuilt around the 1.16.2 states: the parameters the game sets and the state names it asks
 * for, with the 1.16.2 clips, speeds, loops and blend times.
 *
 * 1.16.2 picked one of four cheers at random. The game now only fires one trigger, so the idle
 * loop is split into four copies that play in turn, and each copy leads to a different cheer.
 */

/** Animator.StringToHash. */
internal fun stringToHash(value: String): Long = CRC32().apply { update(value.toByteArray(Charsets.UTF_8)) }.value

@Suppress("UNCHECKED_CAST")
internal fun <T> deepCopy(value: T): T = when (value) {
    is Map<*, *> -> LinkedHashMap<Any?, Any?>().also { m -> for ((k, v) in value) m[k] = deepCopy(v) } as T
    is List<*> -> value.mapTo(ArrayList()) { deepCopy(it) } as T
    is ByteArray -> value.copyOf() as T
    else -> value
}

@Suppress("UNCHECKED_CAST")
private fun Any?.tree(): MutableMap<String, Any?> = this as MutableMap<String, Any?>

/** The data of an offset-pointer wrapped element, as compiled controllers store them. */
private fun Any?.data(): MutableMap<String, Any?> = tree().map("data")

/** A state of a 1.16.2 controller: its clip, speed, looping and write-defaults setting. */
class LegacyState(val clip: Key, val speed: Float, val loop: Boolean, val writeDefaults: Boolean)

/** The states of a 1.16.2 AnimatorController, by name. */
fun legacyStates(src: Side, controller: Key): Map<String, LegacyState> {
    val tree = src.obj.getValue(controller).read()
    val names = tree.list("m_TOS").associate { val (hash, name) = it as Pair<*, *>; (hash as Number).toLong() to name.toString() }
    val clips = tree.list("m_AnimationClips").map { Key(controller.file, it.tree().pathId) }
    val machine = tree.map("m_Controller").list("m_StateMachineArray").first().data()
    val out = LinkedHashMap<String, LegacyState>()
    for (element in machine.list("m_StateConstantArray")) {
        val state = element.data()
        val node = state.list("m_BlendTreeConstantArray").firstOrNull()?.data()?.list("m_NodeArray")?.firstOrNull()?.data() ?: continue
        val clip = (node["m_ClipID"] as Number).toInt()
        if (clip !in clips.indices) continue
        val name = names[(state["m_NameID"] as Number).toLong()] ?: continue
        out[name] = LegacyState(clips[clip], (state["m_Speed"] as Number).toFloat(), state["m_Loop"] == true, state["m_WriteDefaultValues"] == true)
    }
    return out
}

private const val IF = 1
private const val IF_NOT = 2

private class Transition(
    val to: String,
    val conditions: List<Pair<Int, String>> = emptyList(),
    val duration: Float = 0f,
    val exitTime: Float? = null,
)

private class State(val name: String, val legacy: LegacyState?, val transitions: List<Transition>)

private const val IDLE_COPIES = 4
private const val RECOIL = "recoil_big_freezeFrame"
private const val SELECT = "OnSelect"
private const val TRAINING = "JumpingRope_rigA"

// 1.16.2 chose StateIndex 0 to 3 at random, which led to these four cheers.
private val CHEERS = listOf("Cheer_v0_rigA", "Cheer_v2", "Cheer_v3", "Cheer_v4")

private fun idleName(copy: Int) = if (copy == 0) "01Idle" else "01Idle ${copy + 1}"
private fun armedName(copy: Int) = if (copy == 0) "02IdleWeapon" else "02IdleWeapon ${copy + 1}"

/** The legacy states the controller uses; the clips the per-unit override controllers replace. */
val LEGACY_STATES = listOf("idle_rigA", SELECT, RECOIL, TRAINING) + CHEERS

/**
 * Builds the controller from [base], the game's own unit controller, which gives the layout, the
 * parameters and the death state. [legacy] are the 1.16.2 states; [clipId] gives the path id each
 * of their clips was copied to.
 */
fun legacyUnitAnimator(base: Map<String, Any?>, legacy: Map<String, LegacyState>, clipId: (Key) -> Long): MutableMap<String, Any?> {
    val out = deepCopy(base).tree()
    val controller = out.map("m_Controller")
    val machine = controller.list("m_StateMachineArray").single().data()
    val baseNames = out.list("m_TOS").associate { val (hash, name) = it as Pair<*, *>; (hash as Number).toLong() to name.toString() }
    val baseStates = machine.list("m_StateConstantArray")
    val parameters = controller.map("m_Values").map("data").list("m_ValueArray").map { (it.tree()["m_ID"] as Number).toLong() }.toSet()

    fun hash(name: String) = stringToHash(name)
    fun param(name: String) = hash(name).also { require(it in parameters) { "The game's unit controller has no $name parameter" } }

    // The death state stays the game's own: 1.16.2 had no death animation, and the game times the
    // fall with it.
    val deathAny = machine.list("m_AnyStateTransitionConstantArray").map { it.data() }.first { t ->
        t.list("m_ConditionConstantArray").any { (it.data()["m_EventID"] as Number).toLong() == param("Death") }
    }
    val deathState = baseStates[(deathAny["m_DestinationState"] as Number).toInt()]
    val death = baseNames.getValue((deathState.data()["m_NameID"] as Number).toLong())
    val deathClip = out.list("m_AnimationClips")[(deathState.data().list("m_BlendTreeConstantArray").single().data()
        .list("m_NodeArray").single().data()["m_ClipID"] as Number).toInt()]

    val idle = legacy.getValue("idle_rigA")
    val states = ArrayList<State>()
    states += State("Start", null, listOf(Transition(idleName(0), listOf(IF_NOT to "Weapon")), Transition(armedName(0), listOf(IF to "Weapon"))))
    for (copy in 0 until IDLE_COPIES) {
        val next = (copy + 1) % IDLE_COPIES
        states += State(
            idleName(copy), idle,
            listOf(
                Transition(RECOIL, listOf(IF to "Shoot"), 0.10f),
                Transition(SELECT, listOf(IF to "Weapon")),
                Transition(CHEERS[copy], listOf(IF to "Celebrate"), 0.25f),
                Transition(idleName(next), exitTime = 1f),
            ),
        )
    }
    for (copy in 0 until IDLE_COPIES) {
        val next = (copy + 1) % IDLE_COPIES
        // 1.16.2 had no deselect animation: an armed unit goes back to the plain idle when its
        // loop ends, which the two share.
        states += State(
            armedName(copy), idle,
            listOf(
                Transition(RECOIL, listOf(IF to "Shoot"), 0.10f),
                Transition(CHEERS[copy], listOf(IF to "Celebrate"), 0.25f),
                Transition(idleName(next), listOf(IF_NOT to "Weapon"), exitTime = 1f),
                Transition(armedName(next), exitTime = 1f),
            ),
        )
    }
    states += State(SELECT, legacy.getValue(SELECT), listOf(Transition(armedName(0), duration = 0.10f, exitTime = 0.80f)))
    states += State(
        RECOIL, legacy.getValue(RECOIL),
        listOf(
            Transition(RECOIL, listOf(IF to "Shoot"), 0.25f),
            Transition(armedName(0), listOf(IF to "Weapon"), 0.05f, 0.95f),
            Transition(idleName(0), listOf(IF_NOT to "Weapon"), 0.05f, 0.95f),
        ),
    )
    for (cheer in CHEERS) states += State(cheer, legacy.getValue(cheer), emptyList())
    states += State(TRAINING, legacy.getValue(TRAINING), emptyList())
    val anyTransitions = listOf(
        Transition(idleName(0), listOf(IF to "Idle", IF_NOT to "Weapon"), 0.25f),
        Transition(armedName(0), listOf(IF to "Idle", IF to "Weapon"), 0.25f),
        Transition(death, listOf(IF to "Death"), (deathAny["m_TransitionDuration"] as Number).toFloat()),
        Transition(TRAINING, listOf(IF to "Training"), 0.10f),
    )

    val clips = states.mapNotNull { it.legacy?.clip }.distinct()
    val names = states.map { it.name } + death
    val index = names.withIndex().associate { (i, n) -> n to i }
    val tos = LinkedHashMap<Long, String>()
    for (id in parameters) tos[id] = baseNames.getValue(id)
    tos[hash("Base Layer")] = "Base Layer"
    for (n in names) {
        tos[hash(n)] = n
        tos[hash("Base Layer.$n")] = "Base Layer.$n"
    }

    val stateTemplate = baseStates.first { it.data().list("m_BlendTreeConstantArray").isNotEmpty() }
    val emptyTemplate = baseStates.first { it.data().list("m_BlendTreeConstantArray").isEmpty() }
    val transitionTemplate = baseStates.flatMap { it.data().list("m_TransitionConstantArray") }
        .first { it.data().list("m_ConditionConstantArray").isNotEmpty() }
    val conditionTemplate = transitionTemplate.data().list("m_ConditionConstantArray").first()

    fun transition(t: Transition, id: String, fullPath: String): Any? {
        tos[hash(id)] = id
        tos[hash(fullPath)] = fullPath
        val element = deepCopy(transitionTemplate)
        val d = element.data()
        d["m_DestinationState"] = index.getValue(t.to).toLong()
        d["m_FullPathID"] = hash(fullPath)
        d["m_ID"] = hash(id)
        d["m_UserID"] = 0L
        d["m_TransitionDuration"] = t.duration
        d["m_TransitionOffset"] = 0f
        d["m_ExitTime"] = t.exitTime ?: 0f
        d["m_HasExitTime"] = t.exitTime != null
        d["m_HasFixedDuration"] = true
        d["m_InterruptionSource"] = 0
        d["m_OrderedInterruption"] = true
        d["m_CanTransitionToSelf"] = true
        d["m_ConditionConstantArray"] = t.conditions.mapTo(ArrayList()) { (mode, parameter) ->
            deepCopy(conditionTemplate).also { c ->
                val cd = c.data()
                cd["m_ConditionMode"] = mode.toLong()
                cd["m_EventID"] = param(parameter)
                cd["m_EventThreshold"] = 0f
                cd["m_ExitTime"] = 0f
            }
        }
        return element
    }

    val compiled = ArrayList<Any?>()
    for (s in states) {
        val element = deepCopy(if (s.legacy == null) emptyTemplate else stateTemplate)
        val d = element.data()
        d["m_NameID"] = hash(s.name)
        d["m_PathID"] = hash("Base Layer.${s.name}")
        d["m_FullPathID"] = hash("Base Layer.${s.name}")
        d["m_TagID"] = 0L
        d["m_SpeedParamID"] = 0L
        d["m_MirrorParamID"] = 0L
        d["m_CycleOffsetParamID"] = 0L
        d["m_TimeParamID"] = 0L
        d["m_Speed"] = s.legacy?.speed ?: 1f
        d["m_CycleOffset"] = 0f
        d["m_Loop"] = s.legacy?.loop ?: true
        d["m_WriteDefaultValues"] = s.legacy?.writeDefaults ?: true
        if (s.legacy != null) {
            val node = d.list("m_BlendTreeConstantArray").single().data().list("m_NodeArray").single().data()
            node["m_ClipID"] = clips.indexOf(s.legacy.clip).toLong()
            node["m_Duration"] = 1f
            node["m_CycleOffset"] = 0f
        }
        d["m_TransitionConstantArray"] = s.transitions.mapTo(ArrayList()) { t ->
            transition(t, "${s.name} -> ${t.to}", "Base Layer.${s.name} -> Base Layer.${t.to}")
        }
        compiled += element
    }
    compiled += deepCopy(deathState).also { element ->
        val d = element.data()
        d["m_TransitionConstantArray"] = ArrayList<Any?>()
        d.list("m_BlendTreeConstantArray").single().data().list("m_NodeArray").single().data()["m_ClipID"] = clips.size.toLong()
    }
    machine["m_StateConstantArray"] = compiled
    machine["m_AnyStateTransitionConstantArray"] = anyTransitions.mapTo(ArrayList()) { t ->
        transition(t, "AnyState -> ${t.to}", "Entry -> Base Layer.${t.to}")
    }
    machine["m_DefaultState"] = 0L

    out["m_Name"] = "LegacyUnitAnimator"
    // The size reserves memory for the compiled controller as the game loads it. This one has more
    // states than the game's, so it reserves well over what it needs.
    out["m_ControllerSize"] = maxOf((out["m_ControllerSize"] as Number).toLong() * 4, 32768L)
    out["m_TOS"] = tos.entries.sortedBy { it.key }.mapTo(ArrayList()) { Pair(it.key, it.value) }
    out["m_AnimationClips"] = (clips.map { pptr(0, clipId(it)) } + listOf(deepCopy(deathClip))).toMutableList()
    out.map("m_StateMachineBehaviourVectorDescription").let {
        it["m_StateMachineBehaviourRanges"] = ArrayList<Any?>()
        it["m_StateMachineBehaviourIndices"] = ArrayList<Any?>()
    }
    out["m_StateMachineBehaviours"] = ArrayList<Any?>()
    return out
}
