package app.castlebusters.generator.oldskins

import app.castlebusters.generator.unity.ANIMATOR_CONTROLLER
import app.castlebusters.generator.unity.ANIMATOR_OVERRIDE_CONTROLLER
import app.castlebusters.generator.unity.SPRITE_RENDERER
import app.castlebusters.generator.unity.SerializedFile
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
 * Animator): the legacy scripts no longer exist in the game.
 */

private val KEEP = setOf("Transform", "SpriteRenderer", "SortingGroup", "Animator")
private val ANIMATION_TYPES = setOf("AnimatorController", "AnimatorOverrideController", "AnimationClip")

// The game's state machine fires triggers the legacy controller never declared, so it is kept and
// fed the legacy clips: clip slot of the base controller -> legacy clip that fills it. Clip names
// carry a numeric suffix, so both sides are matched by prefix.
private val SLOT_MAP = mapOf(
    "23Idle" to "idle_rigA",
    "22IdleWeapon" to "idle_rigA",
    "21WeaponTransition" to "OnSelect",
    "26WeaponRecoil01Long" to "recoil_big_freezeFrame_rigA",
    "28Hit" to "recoil_big_freezeFrame_rigA",
    "24CelebrationIntro" to "Cheer_v0_rigA",
    "25CelebrationIdle" to "Cheer_v1_rigA",
    "10TrainingLoop" to "JumpingRope_rigA",
    // 31DeathFalling has no legacy counterpart and stays as it is.
)

// UnitData icons to point at the legacy art. 1.16.2 keeps the legacy icons in these fields.
private val ICON_FIELDS = listOf("_unitIcon", "_questIcon", "_wholeBodyWhiteOutline")

private class Collected(
    val transforms: List<Key>,
    val gameObjects: List<Key>,
    val components: List<Pair<Key, String>>,
    val sprites: MutableList<Key>,
    val textures: MutableList<Key>,
    val animations: List<Key>,
)

/** Transforms, their GameObjects, the kept components, and the sprites, textures and animations they use. */
private fun collect(src: Side, root: Key): Collected {
    val transforms = src.subtree(root)
    val gameObjects = ArrayList<Key>()
    val components = ArrayList<Pair<Key, String>>()
    for (t in transforms) {
        val g = src.gameObjectOf(t)
        gameObjects += g
        for ((c, type) in src.comps(g)) if (type in KEEP) components += c to type
    }
    val file = root.file
    val sprites = HashSet<Long>()
    for ((c, type) in components) {
        if (type == "SpriteRenderer") src.obj.getValue(c).read().map("m_Sprite").pathId.let { if (it != 0L) sprites += it }
    }
    val textures = HashSet<Long>()
    for (s in sprites) {
        src.obj.getValue(Key(file, s)).read().map("m_RD").map("texture").pathId.let { if (it != 0L) textures += it }
    }
    val animations = HashSet<Key>()
    for ((c, type) in components) {
        if (type != "Animator") continue
        val controller = src.obj.getValue(c).read().map("m_Controller").pathId
        if (controller != 0L) animations += animationClosure(src, Key(file, controller))
    }
    fun keys(ids: Set<Long>) = ids.sorted().mapTo(ArrayList()) { Key(file, it) }
    return Collected(transforms, gameObjects, components, keys(sprites), keys(textures), animations.sortedBy { it.pathId })
}

/** The controllers and clips reachable from an Animator's controller. */
private fun animationClosure(src: Side, start: Key): Set<Key> {
    val out = HashSet<Key>()
    val stack = ArrayDeque(listOf(start))
    while (stack.isNotEmpty()) {
        val k = stack.removeLast()
        if (k in out) continue
        val o = src.obj[k]
        if (o == null || o.typeName !in ANIMATION_TYPES) continue
        out += k
        val tree = try { o.read() } catch (_: Exception) { continue }
        walkPptrs(tree) { p -> if (p.pathId != 0L) stack.addLast(Key(k.file, p.pathId)) }
    }
    return out
}

/** `23Idle_018` -> `23Idle`; `Cheer_v0_rigB` stays as it is. */
private fun slotPrefix(name: String): String {
    val i = name.lastIndexOf('_')
    val tail = name.substring(i + 1)
    return if (i > 0 && tail.isNotEmpty() && tail.all(Char::isDigit)) name.substring(0, i) else name
}

private fun clipName(side: Side, key: Key): String? {
    val o = side.obj[key] ?: return null
    return try { o.read()["m_Name"]?.toString() } catch (_: Exception) { null }
}

/** The base controller every unit's override controller wraps, and its clips by slot. */
private class BaseAnimator(val key: Key, val slots: Map<String, Key>, val template: UnityObject)

private fun baseAnimator(dst: Side): BaseAnimator? {
    for ((k, o) in dst.obj) {
        if (o.classId != ANIMATOR_OVERRIDE_CONTROLLER) continue
        val tree = o.read()
        val baseKey = Key(k.file, tree.map("m_Controller").pathId)
        val base = dst.obj[baseKey]
        if (base == null || base.read()["m_Name"] != "NewUnitAnimator__Base") continue
        val slots = LinkedHashMap<String, Key>()
        for (clip in tree.list("m_Clips")) {
            @Suppress("UNCHECKED_CAST")
            val original = Key(k.file, (clip as Map<String, Any?>).map("m_OriginalClip").pathId)
            val name = clipName(dst, original)
            if (!name.isNullOrEmpty()) slots[slotPrefix(name)] = original
        }
        if (slots.isNotEmpty()) return BaseAnimator(baseKey, slots, o)
    }
    return null
}

/**
 * Legacy clip name -> clip for one unit. Most units use an AnimatorOverrideController over the
 * default controller; some use the default controller itself, whose clips are the originals.
 */
private fun legacySlotClips(src: Side, animator: Key): Map<String, Key> {
    val controller = Key(animator.file, src.obj.getValue(animator).read().map("m_Controller").pathId)
    val o = src.obj[controller] ?: return emptyMap()
    val out = LinkedHashMap<String, Key>()
    when (o.classId) {
        ANIMATOR_OVERRIDE_CONTROLLER -> for (clip in o.read().list("m_Clips")) {
            @Suppress("UNCHECKED_CAST")
            clip as Map<String, Any?>
            val original = Key(controller.file, clip.map("m_OriginalClip").pathId)
            val override = Key(controller.file, clip.map("m_OverrideClip").pathId)
            val name = clipName(src, original)
            if (!name.isNullOrEmpty()) out[name] = if (override.pathId != 0L) override else original
        }
        ANIMATOR_CONTROLLER -> for (clip in o.read().list("m_AnimationClips")) {
            @Suppress("UNCHECKED_CAST")
            val k = Key(controller.file, (clip as Map<String, Any?>).pathId)
            val name = clipName(src, k)
            if (!name.isNullOrEmpty()) out[name] = k
        }
    }
    return out
}

/** A material already used by one of the target's SpriteRenderers. */
private fun spriteMaterial(dst: Side): Map<String, Any?> {
    for (o in dst.bundle.objects) {
        if (o.classId != SPRITE_RENDERER) continue
        val materials = try { o.read().list("m_Materials") } catch (_: Exception) { continue }
        @Suppress("UNCHECKED_CAST")
        val first = materials.firstOrNull() as? Map<String, Any?> ?: continue
        if (first.pathId != 0L) return first
    }
    error("No sprite material found in the target datapack")
}

private class UnitRigCopier(
    private val src: Side,
    private val dst: Side,
    private val unitSpec: List<Field>,
    private val unitVisualSpec: List<Field>,
) : Inserter(dst) {
    private val nextId = HashMap<SerializedFile, Long>()

    // Sprites, textures and clips shared between units are copied once.
    private val copied = HashMap<Key, Long>()

    private fun alloc(sf: SerializedFile): Long =
        (nextId[sf]?.plus(1) ?: (sf.objects.keys.max() + 1)).also { nextId[sf] = it }

    fun copyUnit(cardId: String, material: Map<String, Any?>, base: BaseAnimator?): String {
        val su = src.byCard[cardId]
        val du = dst.byCard[cardId]
        if (su == null || du == null) return fmt("%-13s skipped: missing UnitData", cardId)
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
        if (model == null) return fmt("%-13s skipped: no Model under Visual", cardId)
        // The new rig is whichever child of Model has an Animator; some units have two.
        val rigs = dst.children(model).filter { t -> dst.comps(dst.gameObjectOf(t)).any { it.second == "Animator" } }
        if (rigs.isEmpty()) return fmt("%-13s skipped: no Animator rig under Model", cardId)

        val sf = dst.obj.getValue(model).file
        val c = collect(src, root)
        val sprites = c.sprites
        val textures = c.textures

        val icons = ArrayList<Pair<String, Key>>()
        for (field in ICON_FIELDS) {
            val pathId = su.ptr(field)?.pathId ?: 0L
            if (pathId == 0L) continue
            val k = Key(su.key.file, pathId)
            if (k in src.obj) icons += field to k
        }
        for ((_, k) in icons) {
            if (k in sprites) continue
            sprites += k
            val texture = Key(k.file, src.obj.getValue(k).read().map("m_RD").map("texture").pathId)
            if (texture.pathId != 0L && texture !in textures) textures += texture
        }

        val kept = c.components.mapTo(HashSet()) { it.first }
        val own = c.transforms + c.gameObjects + c.components.map { it.first }
        // Transforms are also kept components, so each gets two ids and keeps the second.
        val ids = LinkedHashMap<Key, Long>()
        for (k in own) ids[k] = alloc(sf)
        val newAssets = LinkedHashSet<Key>()
        for (k in sprites + textures + c.animations) {
            ids[k] = copied[k] ?: alloc(sf).also { copied[k] = it; newAssets += k }
        }
        val controllerId = if (base != null) alloc(sf) else null

        fun fix(tree: MutableMap<String, Any?>): MutableMap<String, Any?> {
            walkPptrs(tree) { p ->
                if (p.pathId != 0L) {
                    p["m_FileID"] = 0
                    p["m_PathID"] = ids[Key(root.file, p.pathId)] ?: 0L // not copied: cleared
                }
            }
            return tree
        }

        for (k in textures) {
            if (k !in newAssets) continue
            val tree = src.obj.getValue(k).read()
            inlineStream(src, tree)
            insert(sf, ids.getValue(k), "Texture2D", fix(tree))
        }
        for (k in sprites) {
            if (k !in newAssets) continue
            val tree = src.obj.getValue(k).read()
            tree["m_AtlasTags"] = mutableListOf<Any?>()
            tree["m_SpriteAtlas"] = pptr(0, 0L)
            insert(sf, ids.getValue(k), "Sprite", fix(tree))
        }
        for (k in c.animations) {
            if (k !in newAssets) continue
            val o = src.obj.getValue(k)
            insert(sf, ids.getValue(k), o.typeName, fix(o.read()))
        }

        var animator: Key? = null
        for ((k, type) in c.components) {
            val tree = fix(src.obj.getValue(k).read())
            when (type) {
                // Legacy materials are not copied: the renderer gets the game's own sprite material.
                "SpriteRenderer" -> tree["m_Materials"] = mutableListOf<Any?>(LinkedHashMap(material))
                "Animator" -> {
                    animator = k
                    tree["m_Avatar"] = pptr(0, 0L)
                    if (controllerId != null) tree["m_Controller"] = pptr(0, controllerId)
                }
            }
            insert(sf, ids.getValue(k), type, tree)
        }

        for (k in c.gameObjects) {
            val tree = src.obj.getValue(k).read()
            tree["m_Component"] = tree.list("m_Component").filterTo(ArrayList()) {
                @Suppress("UNCHECKED_CAST")
                val component = Key(root.file, (it as Map<String, Any?>).map("component").pathId)
                component in kept || component in ids
            }
            tree["m_IsActive"] = true
            insert(sf, ids.getValue(k), "GameObject", fix(tree))
        }

        for (k in c.transforms) {
            val tree = src.obj.getValue(k).read()
            @Suppress("UNCHECKED_CAST")
            tree["m_Children"] = tree.list("m_Children").filterTo(ArrayList()) { Key(root.file, (it as Map<String, Any?>).pathId) in ids }
            fix(tree)
            // The legacy root keeps its own transform: both versions scale the prefab root alike and
            // Visual/Model are identity, so the rig lands where it was in 1.16.2.
            if (k == root) tree["m_Father"] = pptr(0, model.pathId)
            insert(sf, ids.getValue(k), "Transform", tree)
        }

        var slots = 0
        if (base != null && controllerId != null && animator != null) {
            val legacy = legacySlotClips(src, animator)
            val tree = base.template.read()
            tree["m_Name"] = "${cardId}_LegacyClips"
            tree["m_Controller"] = pptr(0, base.key.pathId)
            val clips = ArrayList<Any?>()
            for ((prefix, original) in base.slots) {
                val clip = legacy[SLOT_MAP[prefix] ?: continue]?.let(ids::get) ?: continue
                clips += linkedMapOf<String, Any?>("m_OriginalClip" to pptr(0, original.pathId), "m_OverrideClip" to pptr(0, clip))
            }
            tree["m_Clips"] = clips
            slots = clips.size
            insert(sf, controllerId, "AnimatorOverrideController", tree)
        }

        // Hang the legacy rig under Model and switch the new rig off.
        val modelObject = dst.obj.getValue(model)
        modelObject.save(modelObject.read().also { it.list("m_Children").add(pptr(0, ids.getValue(root))) })
        for (rig in rigs) {
            val o = dst.obj.getValue(dst.gameObjectOf(rig))
            o.save(o.read().also { it["m_IsActive"] = false })
        }

        // UnitVisual flips the model when _mirrorDirection is set: the new art faces left and is
        // flipped, the legacy art already faces right.
        var mirrored = false
        if (visual != null) {
            val unitVisual = dst.comps(dst.gameObjectOf(visual)).firstOrNull { (k, type) -> type == "MonoBehaviour" && dst.mono[k] == "UnitVisual" }
            if (unitVisual != null) {
                patchMono(dst, unitVisual.first, unitVisualSpec, "_mirrorDirection") { raw, at -> raw[at] = 0 }
                mirrored = true
            }
        }

        var iconCount = 0
        for ((field, k) in icons) {
            val id = ids[k] ?: continue
            patchMono(dst, du.key, unitSpec, field) { raw, at -> raw.putPtr(at, 0, id) }
            iconCount++
        }

        return fmt(
            "%-13s %-22s -> %-18s +%d obj  %d icons  %d anim slots  mirror=%s",
            cardId, src.name(src.unitPrefabKey(su)), dst.name(prefab), own.size + newAssets.size, iconCount, slots,
            if (mirrored) "off" else "UNCHANGED",
        )
    }
}

/** Gives every unit both versions have its 1.16.2 rig, animations and card art. */
fun portUnitRigs(src: Side, dst: Side, unitSpec: List<Field>, unitVisualSpec: List<Field>) {
    val cards = src.byCard.keys.intersect(dst.byCard.keys).sorted()
    val material = spriteMaterial(dst)
    val base = baseAnimator(dst)
    if (base == null) {
        println("warning: NewUnitAnimator__Base not found; leaving legacy animators")
    } else {
        println("base animator ${dst.obj.getValue(base.key).read()["m_Name"]} with ${base.slots.size} clip slots")
    }
    val copier = UnitRigCopier(src, dst, unitSpec, unitVisualSpec)
    for (card in cards) println(copier.copyUnit(card, material, base))
    println(fmt("inserted %d objects, %.1f MB of inlined texture data", copier.added, copier.textureBytes / 1e6))
}
