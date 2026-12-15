package app.castlebusters.generator.oldskins

import app.castlebusters.generator.unity.ANIMATION
import app.castlebusters.generator.unity.ANIMATOR_CONTROLLER
import app.castlebusters.generator.unity.ANIMATOR_OVERRIDE_CONTROLLER
import app.castlebusters.generator.unity.MATERIAL
import app.castlebusters.generator.unity.PPtrMap
import app.castlebusters.generator.unity.SPRITE
import app.castlebusters.generator.unity.SPRITE_RENDERER
import app.castlebusters.generator.unity.UnityObject
import app.castlebusters.generator.unity.list
import app.castlebusters.generator.unity.map
import app.castlebusters.generator.unity.pathId
import app.castlebusters.generator.unity.pptr
import app.castlebusters.generator.unity.walkPptrs

/*
 * Units. Later versions removed the legacy unit prefabs, but UnitVisual takes as the unit's model
 * whichever Animator under Visual is active (GetComponentInChildren skips inactive objects). So
 * the 1.16.2 rig is copied in beside the new one under Visual/Model and the new rig is switched
 * off. Only engine components are copied (GameObject, Transform, SpriteRenderer, SortingGroup,
 * Animator): the legacy scripts no longer exist in the game, so what they did is redone with what
 * the game has:
 *  - animations: a controller with the 1.16.2 states that the game's own parameters drive (see
 *    LegacyAnimator.kt), playing each unit's 1.16.2 clips
 *  - aiming: the game's angler turns the node the 1.16.2 angler turned. The angler adds its turn
 *    to the node's current rotation, which no clip resets on the legacy rig, so a looping one-key
 *    clip holds the node at rest before the angler runs each frame
 *  - training sweat: the game's sweat particles move to where the 1.16.2 head carried them
 *  - Wolfie's other form, where 1.16.2 swapped the head sprite: a copy of the rig with the other
 *    head becomes the game's alternate model
 * Units added after the redesign have no old design and keep their own.
 */

private val KEEP = setOf("Transform", "SpriteRenderer", "SortingGroup", "Animator")

// UnitData icons to point at the legacy art. 1.16.2 keeps the legacy icons in these fields.
private val ICON_FIELDS = listOf("_unitIcon", "_questIcon", "_wholeBodyWhiteOutline")

// The node the 1.16.2 angler turned. No 1.16.2 clip keys it.
private const val AIM_NODE = "UpperPart-DontAnimate"

private val CURVE_LISTS = listOf(
    "m_RotationCurves", "m_CompressedRotationCurves", "m_EulerCurves", "m_PositionCurves",
    "m_ScaleCurves", "m_FloatCurves", "m_PPtrCurves",
)

private class Collected(val transforms: List<Key>, val gameObjects: List<Key>, val components: List<Pair<Key, String>>) {
    /** One new id per object; a Transform is listed both as a transform and as a component. */
    fun keys(): Set<Key> = LinkedHashSet(transforms + gameObjects + components.map { it.first })
}

/** Transforms under [root] with their GameObjects and kept components, leaving out switched-off branches. */
private fun collect(src: Side, root: Key): Collected {
    val transforms = src.subtree(root)
    val gameObjects = ArrayList<Key>()
    val components = ArrayList<Pair<Key, String>>()
    for (t in transforms) {
        val g = src.gameObjectOf(t)
        gameObjects += g
        for ((c, type) in src.comps(g)) if (type in KEEP) components += c to type
    }
    return Collected(transforms, gameObjects, components)
}

/** The object a PPtr held by [holder] points to, if it is in the same file. */
private fun local(holder: Key, p: Any?): Key? {
    @Suppress("UNCHECKED_CAST")
    val m = p as? Map<String, Any?> ?: return null
    return if ((m["m_FileID"] as? Number)?.toInt() == 0 && m.pathId != 0L) Key(holder.file, m.pathId) else null
}

private class UnitRigCopier(
    private val src: Side,
    private val dst: Side,
    private val unitSpec: List<Field>,
    private val unitVisualSpec: List<Field>,
) : Inserter(dst) {
    private val base = dst.obj.entries.firstOrNull { (_, o) ->
        o.classId == ANIMATOR_CONTROLLER && runCatching { o.read()["m_Name"] }.getOrNull() == "NewUnitAnimator__Base"
    }?.key ?: error("NewUnitAnimator__Base not found in the target")

    // Units, their controllers and everything added here live in one file.
    private val sf = base.file
    private var lastId = sf.objects.keys.max()
    private fun alloc() = ++lastId

    private val overrideTemplate = dst.obj.values.first { it.file == sf && it.classId == ANIMATOR_OVERRIDE_CONTROLLER }.read()
    private val animationTemplate = dst.obj.values.first { it.file == sf && it.classId == ANIMATION }.read()

    // The game's Animation components play legacy clips; one of them shapes the rest clip.
    private val clipTemplate = dst.obj.getValue(Key(sf, animationTemplate.map("m_Animation").pathId)).read()
        .also { check(it["m_Legacy"] == true) { "${it["m_Name"]} is not a legacy clip" } }

    private val targetMaterials = LinkedHashMap<String, Long>().apply {
        for (o in sf.objects.values) {
            if (o.classId != MATERIAL) continue
            runCatching { o.read()["m_Name"]?.toString() }.getOrNull()?.let { putIfAbsent(it, o.pathId) }
        }
    }
    private val defaultMaterial = sf.objects.values.firstNotNullOf { o ->
        if (o.classId != SPRITE_RENDERER) return@firstNotNullOf null
        runCatching { o.read().list("m_Materials").firstOrNull() }.getOrNull()?.let { local(Key(sf, o.pathId), it) }?.pathId
    }
    private val legacyMaterialNames = HashMap<Key, String?>()

    // Assets shared between units are copied once.
    private val copied = HashMap<Key, Long>()
    private val bridges = HashMap<Key, Bridge>()
    private val restClips = HashMap<List<Float>, Long>()

    // read() returns the loaded data, so changes to one object are made on one tree.
    private val edited = HashMap<UnityObject, MutableMap<String, Any?>>()

    private fun edit(o: UnityObject, change: (MutableMap<String, Any?>) -> Unit) {
        val tree = edited.getOrPut(o) { o.read() }
        change(tree)
        o.save(tree)
    }

    private fun copyTexture(k: Key): Long = copied.getOrPut(k) {
        val tree = src.obj.getValue(k).read()
        inlineStream(src, tree)
        walkPptrs(tree, ::clearPptr)
        alloc().also { insert(sf, it, "Texture2D", tree) }
    }

    private fun copySprite(k: Key): Long = copied.getOrPut(k) {
        val tree = src.obj.getValue(k).read()
        tree["m_AtlasTags"] = mutableListOf<Any?>()
        tree["m_SpriteAtlas"] = pptr(0, 0L)
        val texture = local(k, tree.map("m_RD")["texture"])
        val textureId = texture?.let(::copyTexture)
        walkPptrs(tree) { p ->
            val isTexture = texture != null && local(k, p) == texture
            clearPptr(p)
            if (isTexture) p["m_PathID"] = textureId
        }
        alloc().also { insert(sf, it, "Sprite", tree) }
    }

    /** A clip, with the sprites its sprite-swap keys show. */
    private fun copyClip(k: Key): Long = copied.getOrPut(k) {
        val tree = src.obj.getValue(k).read()
        walkPptrs(tree) { p ->
            val sprite = local(k, p)?.takeIf { src.obj[it]?.classId == SPRITE }
            clearPptr(p)
            if (sprite != null) p["m_PathID"] = copySprite(sprite)
        }
        alloc().also { insert(sf, it, "AnimationClip", tree) }
    }

    /** The target material named like the legacy one, else the game's sprite material. */
    private fun material(holder: Key, p: Any?): PPtrMap {
        val ref = (p as? Map<*, *>)?.let { Ptr((it["m_FileID"] as Number).toInt(), (it["m_PathID"] as Number).toLong()) }
        val name = src.resolve(holder.file, ref)?.let { k ->
            legacyMaterialNames.getOrPut(k) { runCatching { src.obj[k]?.read()?.get("m_Name")?.toString() }.getOrNull() }
        }
        return pptr(0, name?.let(targetMaterials::get) ?: defaultMaterial)
    }

    private class Bridge(val id: Long, val clips: Map<Key, Long>)

    /** The controller built from the 1.16.2 controller [legacy], with that controller's clips. */
    private fun bridge(legacy: Key): Bridge = bridges.getOrPut(legacy) {
        val states = legacyStates(src, legacy)
        val missing = LEGACY_STATES.filter { it !in states }
        require(missing.isEmpty()) { "${src.obj.getValue(legacy).read()["m_Name"]} has no state named $missing" }
        val clips = LEGACY_STATES.map { states.getValue(it).clip }.distinct().associateWith(::copyClip)
        val tree = legacyUnitAnimator(dst.obj.getValue(base).read(), states, clips::getValue)
        Bridge(alloc().also { insert(sf, it, "AnimatorController", tree) }, clips)
    }

    /** What a copied Animator plays: the shared controller, through the unit's own 1.16.2 clips. */
    private fun controllerFor(cardId: String, animator: Key): Long? {
        val legacy = local(animator, src.obj.getValue(animator).read()["m_Controller"]) ?: return null
        val o = src.obj[legacy] ?: return null
        if (o.classId == ANIMATOR_CONTROLLER) return bridge(legacy).id
        if (o.classId != ANIMATOR_OVERRIDE_CONTROLLER) return null
        val tree = o.read()
        val bridge = bridge(local(legacy, tree["m_Controller"]) ?: return null)
        val clips = ArrayList<Any?>()
        for (pair in tree.list("m_Clips")) {
            @Suppress("UNCHECKED_CAST")
            pair as Map<String, Any?>
            val original = local(legacy, pair["m_OriginalClip"])?.let(bridge.clips::get) ?: continue
            val override = local(legacy, pair["m_OverrideClip"]) ?: continue
            clips += linkedMapOf<String, Any?>("m_OriginalClip" to pptr(0, original), "m_OverrideClip" to pptr(0, copyClip(override)))
        }
        if (clips.isEmpty()) return bridge.id
        val out = deepCopy(overrideTemplate)
        out["m_Name"] = "${cardId}_Legacy"
        out["m_Controller"] = pptr(0, bridge.id)
        out["m_Clips"] = clips
        return alloc().also { insert(sf, it, "AnimatorOverrideController", out) }
    }

    /** A looping legacy clip that holds its own object at [rotation]. */
    private fun restClip(rotation: Map<String, Any?>): Long {
        val q = listOf("x", "y", "z", "w").map { (rotation[it] as Number).toFloat() }
        return restClips.getOrPut(q) {
            fun quat(x: Float, y: Float, z: Float, w: Float) = linkedMapOf<String, Any?>("x" to x, "y" to y, "z" to z, "w" to w)
            fun key(time: Float) = linkedMapOf<String, Any?>(
                "time" to time, "value" to quat(q[0], q[1], q[2], q[3]),
                "inSlope" to quat(0f, 0f, 0f, 0f), "outSlope" to quat(0f, 0f, 0f, 0f), "weightedMode" to 0,
                "inWeight" to quat(1 / 3f, 1 / 3f, 1 / 3f, 1 / 3f), "outWeight" to quat(1 / 3f, 1 / 3f, 1 / 3f, 1 / 3f),
            )
            @Suppress("UNCHECKED_CAST")
            val clip = deepCopy(clipTemplate) as MutableMap<String, Any?>
            clip["m_Name"] = "LegacyAimRest"
            clip["m_Compressed"] = false
            for (f in CURVE_LISTS) clip[f] = ArrayList<Any?>()
            clip["m_RotationCurves"] = arrayListOf<Any?>(
                linkedMapOf(
                    "curve" to linkedMapOf("m_Curve" to arrayListOf<Any?>(key(0f), key(1f)), "m_PreInfinity" to 2, "m_PostInfinity" to 2, "m_RotationOrder" to 4),
                    "path" to "",
                ),
            )
            clip["m_WrapMode"] = 2 // loop
            clip["m_Events"] = ArrayList<Any?>()
            clip.map("m_ClipBindingConstant").let {
                it["genericBindings"] = ArrayList<Any?>()
                it["pptrCurveMapping"] = ArrayList<Any?>()
            }
            alloc().also { insert(sf, it, "AnimationClip", clip) }
        }
    }

    /**
     * Inserts a copy of [c] under [ids]. The copy of [root] hangs under [father], switched on or
     * off by [active]. [aim] gets the rest clip, [extraChildren] are hung under copied transforms,
     * and [sprites] replace the sprites of copied renderers.
     */
    private fun emit(
        c: Collected, root: Key, ids: Map<Key, Long>, father: Long, active: Boolean, controller: Long?,
        aim: Key?, extraChildren: Map<Key, List<Long>>, sprites: Map<Key, Key>,
    ) {
        fun fix(tree: MutableMap<String, Any?>) = walkPptrs(tree) { p ->
            val k = local(root, p)
            p["m_FileID"] = 0
            p["m_PathID"] = k?.let(ids::get) ?: 0L // not copied: cleared
        }

        val extraComponents = HashMap<Key, Long>()
        if (aim != null) {
            val go = src.gameObjectOf(aim)
            val clip = restClip(src.tf.getValue(aim).map("m_LocalRotation"))
            val tree = deepCopy(animationTemplate)
            tree["m_GameObject"] = pptr(0, ids.getValue(go))
            tree["m_Enabled"] = 1
            tree["m_Animation"] = pptr(0, clip)
            tree["m_Animations"] = arrayListOf<Any?>(pptr(0, clip))
            tree["m_WrapMode"] = 0 // the clip's own
            tree["m_PlayAutomatically"] = true
            tree["m_AnimatePhysics"] = false
            tree["m_CullingType"] = 0 // always animate
            val id = alloc()
            insert(sf, id, "Animation", tree)
            extraComponents[go] = id
        }

        for ((k, type) in c.components) {
            if (type == "Transform") continue
            val tree = src.obj.getValue(k).read()
            val sprite = sprites[k] ?: local(k, tree["m_Sprite"])
            val materials = tree.list("m_Materials").map { material(k, it) }
            fix(tree)
            when (type) {
                "SpriteRenderer" -> {
                    tree["m_Materials"] = materials.toMutableList()
                    tree["m_Sprite"] = pptr(0, sprite?.let(::copySprite) ?: 0L)
                }
                "Animator" -> {
                    tree["m_Avatar"] = pptr(0, 0L)
                    tree["m_Controller"] = pptr(0, controller ?: 0L)
                }
            }
            insert(sf, ids.getValue(k), type, tree)
        }

        val rootObject = src.gameObjectOf(root)
        for (k in c.gameObjects) {
            val tree = src.obj.getValue(k).read()
            tree["m_Component"] = tree.list("m_Component").filterTo(ArrayList()) { local(root, (it as Map<*, *>)["component"]) in ids }
            fix(tree)
            extraComponents[k]?.let { tree.list("m_Component") += linkedMapOf<String, Any?>("component" to pptr(0, it)) }
            tree["m_IsActive"] = k != rootObject || active
            insert(sf, ids.getValue(k), "GameObject", tree)
        }

        for (k in c.transforms) {
            val tree = src.obj.getValue(k).read()
            tree["m_Children"] = tree.list("m_Children").filterTo(ArrayList()) { local(root, it) in ids }
            fix(tree)
            for (id in extraChildren[k].orEmpty()) tree.list("m_Children") += pptr(0, id)
            // The legacy root keeps its own transform: both versions scale the prefab root alike and
            // Visual/Model are identity, so the rig lands where it was in 1.16.2.
            if (k == root) tree["m_Father"] = pptr(0, father)
            insert(sf, ids.getValue(k), "Transform", tree)
        }
    }

    /** The names from [ancestor] down to [node], as Transform.Find takes them. */
    private fun pathFrom(ancestor: Key, node: Key): String? {
        val names = ArrayList<String>()
        var cur = node
        while (cur != ancestor) {
            names += src.name(src.gameObjectOf(cur))
            cur = Key(cur.file, src.tf[cur]?.map("m_Father")?.pathId?.takeIf { it != 0L } ?: return null)
        }
        return names.reversed().joinToString("/")
    }

    fun copyUnit(cardId: String): String {
        val su = src.byCard[cardId]
        val du = dst.byCard[cardId]
        if (su == null || du == null) return fmt("%-13s skipped: missing UnitData", cardId)
        // Units added after the redesign have no old design: 1.16.2 gives them another unit's legacy
        // prefab as a placeholder and the same icon in both fields. They keep their own design.
        val legacyIcon = su.ptr("_unitIcon")?.pathId ?: 0L
        if (legacyIcon == 0L || legacyIcon == su.ptr("_newUnitIcon")?.pathId) return fmt("%-13s skipped: no old design", cardId)
        val root = src.legacyVisualRoot(src.unitPrefabKey(su)) ?: return fmt("%-13s skipped: no LegacyUnitVisual node", cardId)

        // The rig goes under <prefab>/Visual/Model.
        val prefab = dst.unitPrefabKey(du)
        var model: Key? = null
        var visual: Key? = null
        for (t in dst.subtree(dst.go2tf[prefab], skipInactive = false)) {
            val name = dst.name(dst.gameObjectOf(t))
            if (name == "Visual" && visual == null) {
                visual = t
            } else if (name == "Model") {
                model = t
                break
            }
        }
        if (model == null || visual == null) return fmt("%-13s skipped: no Visual/Model", cardId)
        if (model.file != sf) return fmt("%-13s skipped: not in %s", cardId, sf.name)
        // The new rig is whichever child of Model has an Animator; some units have two.
        val rigs = dst.children(model).filter { t -> dst.comps(dst.gameObjectOf(t)).any { it.second == "Animator" } }
        if (rigs.isEmpty()) return fmt("%-13s skipped: no Animator rig under Model", cardId)
        val unitVisual = dst.comps(dst.gameObjectOf(visual)).firstOrNull { (k, type) -> type == "MonoBehaviour" && dst.mono[k] == "UnitVisual" }?.first
            ?: return fmt("%-13s skipped: no UnitVisual", cardId)
        val uv = mbParse(dst.obj.getValue(unitVisual).currentData(), unitVisualSpec)

        val c = collect(src, root)
        val animator = c.components.firstOrNull { it.second == "Animator" }?.first
            ?: return fmt("%-13s skipped: the 1.16.2 rig has no Animator", cardId)
        val animatorNode = c.transforms.first { t -> src.comps(src.gameObjectOf(t)).any { it.first == animator } }
        val ids = LinkedHashMap<Key, Long>().apply { for (k in c.keys()) put(k, alloc()) }
        val extraChildren = HashMap<Key, MutableList<Long>>()

        // UnitVisual finds the pivot under the Animator's object.
        val aim = c.transforms.firstOrNull { src.name(src.gameObjectOf(it)) == AIM_NODE && pathFrom(animatorNode, it) != null }
        val aimPath = aim?.let { pathFrom(animatorNode, it) }

        // Wolfie's other form. The game swaps whole models, so the alternate is a second copy of the
        // Animator's object with the 1.16.2 alternate sprites, next to the first and switched off.
        val alternates = (uv["_alternateModels"] as? List<*>)?.size ?: 0
        val swaps = HashMap<Key, Key>()
        if (alternates > 0) {
            for (g in c.gameObjects) {
                val comps = src.comps(g)
                val renderer = comps.firstOrNull { it.second == "SpriteRenderer" }?.first ?: continue
                for ((k, type) in comps) {
                    if (type != "MonoBehaviour" || src.mono[k] != "LegacySpriteSwapper") continue
                    val sprite = mbParse(src.obj.getValue(k).currentData(), LegacySpecs.spriteSwapper).ptr("_alternateSprite")
                    if (sprite != null && sprite.fileId == 0 && sprite.pathId != 0L) swaps[renderer] = Key(k.file, sprite.pathId)
                }
            }
        }
        val alt = if (swaps.isEmpty()) null else collect(src, animatorNode)
        val altIds = LinkedHashMap<Key, Long>().apply { alt?.keys()?.forEach { put(it, alloc()) } }
        val animatorFather = Key(animatorNode.file, src.tf.getValue(animatorNode).map("m_Father").pathId)
        if (alt != null && animatorNode != root) extraChildren.getOrPut(animatorFather) { ArrayList() } += altIds.getValue(animatorNode)

        // Training sweat: the game's particles, under the 1.16.2 head where that carried them.
        var sweat = 0
        val legacyNodes = src.subtree(root, skipInactive = false)
        for (p in uv["_sweatEffects"] as? List<*> ?: emptyList<Any?>()) {
            val ptr = p as? Ptr ?: continue
            if (ptr.fileId != 0 || ptr.pathId == 0L) continue
            val ps = Key(unitVisual.file, ptr.pathId)
            val psObject = Key(ps.file, dst.obj.getValue(ps).read().map("m_GameObject").pathId)
            val psNode = dst.go2tf[psObject] ?: continue
            val legacyNode = legacyNodes.firstOrNull { src.name(src.gameObjectOf(it)) == dst.name(psObject) } ?: continue
            val legacyTree = src.tf.getValue(legacyNode)
            val head = Key(legacyNode.file, legacyTree.map("m_Father").pathId)
            val headId = ids[head] ?: continue
            val oldFather = dst.obj.getValue(Key(psNode.file, dst.tf.getValue(psNode).map("m_Father").pathId))
            edit(oldFather) { t -> t["m_Children"] = t.list("m_Children").filterTo(ArrayList()) { local(psNode, it) != psNode } }
            edit(dst.obj.getValue(psNode)) { t ->
                t["m_Father"] = pptr(0, headId)
                for (f in listOf("m_LocalRotation", "m_LocalPosition", "m_LocalScale")) t[f] = deepCopy(legacyTree[f])
            }
            extraChildren.getOrPut(head) { ArrayList() } += psNode.pathId
            // The 1.16.2 settings, which gave some units their own colour of sweat.
            val legacyPs = src.comps(src.gameObjectOf(legacyNode)).firstOrNull { it.second == "ParticleSystem" }?.first
            if (legacyPs != null) {
                val tree = src.obj.getValue(legacyPs).read()
                val own = tree["m_GameObject"]
                var elsewhere = false
                walkPptrs(tree) { if (it !== own && it.pathId != 0L) elsewhere = true }
                if (!elsewhere) {
                    val target = dst.obj.getValue(ps)
                    tree["m_GameObject"] = target.read()["m_GameObject"]
                    runCatching { target.save(tree) }
                }
            }
            sweat++
        }

        val controller = controllerFor(cardId, animator)
        emit(c, root, ids, model.pathId, active = true, controller, aim, extraChildren, emptyMap())
        if (alt != null) {
            val father = if (animatorNode == root) model.pathId else ids.getValue(animatorFather)
            emit(alt, animatorNode, altIds, father, active = false, controller, aim, emptyMap(), swaps)
        }

        // Hang the legacy rig under Model and switch the new rig off.
        edit(dst.obj.getValue(model)) { t ->
            t.list("m_Children") += pptr(0, ids.getValue(root))
            if (alt != null && animatorNode == root) t.list("m_Children") += pptr(0, altIds.getValue(animatorNode))
        }
        for (rig in rigs) edit(dst.obj.getValue(dst.gameObjectOf(rig))) { it["m_IsActive"] = false }

        // UnitVisual flips the model when _mirrorDirection is set: the new art faces left and is
        // flipped, the legacy art already faces right.
        patchMono(dst, unitVisual, unitVisualSpec, "_mirrorDirection") { raw, at -> raw[at] = 0 }
        // The game's angler turns the 1.16.2 aim node with its own settings, which turn the legacy
        // art the way the 1.16.2 angler did.
        if (aimPath != null) spliceMono(dst, unitVisual, unitVisualSpec, "_pivotPath", monoString(aimPath))
        // 1.16.2 changed nothing for alternate forms it had no sprite for.
        if (alternates > 0) {
            val altObject = alt?.let { altIds.getValue(src.gameObjectOf(animatorNode)) }
            spliceMono(dst, unitVisual, unitVisualSpec, "_alternateModels", monoPtrArray(altObject?.let { a -> List(alternates) { a } } ?: emptyList()))
        }

        check(du.key.file == sf) { "$cardId: UnitData and prefab are in different files" }
        var iconCount = 0
        for (field in ICON_FIELDS) {
            val pathId = su.ptr(field)?.pathId ?: 0L
            if (pathId == 0L || Key(su.key.file, pathId) !in src.obj) continue
            val id = copySprite(Key(su.key.file, pathId))
            patchMono(dst, du.key, unitSpec, field) { raw, at -> raw.putPtr(at, 0, id) }
            iconCount++
        }

        return fmt(
            "%-13s %-22s -> %-18s +%d obj  %d icons  aim=%s  sweat=%d  alt=%s  controller=%s",
            cardId, src.name(src.unitPrefabKey(su)), dst.name(prefab), ids.size + altIds.size, iconCount,
            aimPath ?: "NONE", sweat, if (alternates == 0) "-" else if (alt != null) "${swaps.size} sprite" else "cleared",
            if (controller == null) "NONE" else src.obj[local(animator, src.obj.getValue(animator).read()["m_Controller"])!!]!!.typeName,
        )
    }
}

/** Gives every unit both versions have its 1.16.2 rig, animations and card art. */
fun portUnitRigs(src: Side, dst: Side, unitSpec: List<Field>, unitVisualSpec: List<Field>) {
    val cards = src.byCard.keys.intersect(dst.byCard.keys).sorted()
    val copier = UnitRigCopier(src, dst, unitSpec, unitVisualSpec)
    for (card in cards) println(copier.copyUnit(card))
    println(fmt("inserted %d objects, %.1f MB of inlined texture data", copier.added, copier.textureBytes / 1e6))
}
