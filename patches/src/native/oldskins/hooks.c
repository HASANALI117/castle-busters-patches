/*
 * What Castle Busters 1.16.2 did for units with the old rig (LegacyUnitVisual and
 * UnitAnimationManager), redone for those units in the game's current UnitVisual. The scripts the
 * old rig still needs (UnitAngler, UnitArmIK, LineRendererJumpRopeAnimator, LegacySpriteSwapper)
 * are still in the game and come with the rig; the two that drove them are gone.
 *
 * This code runs inside the game's methods and has no unwind tables: a managed exception thrown
 * through it would end the process. So every Unity object is checked for life before it is used,
 * as the game's own code does.
 */

typedef unsigned char u8;
typedef _Bool bool;
typedef struct { float x, y; } Vector2;

void *il2cpp_domain_get(void);
void *il2cpp_domain_assembly_open(void *domain, const char *name);
void *il2cpp_assembly_get_image(void *assembly);
void *il2cpp_class_from_name(void *image, const char *namespaze, const char *name);
void *il2cpp_class_get_type(void *klass);
void *il2cpp_type_get_object(void *type);
void il2cpp_runtime_class_init(void *klass);
void *il2cpp_string_new(const char *s);

/* Managed methods take the method's MethodInfo last; these ignore it, so it is 0. */
void *Component_get_transform(void *self, void *mi);
void *Component_get_gameObject(void *self, void *mi);
void *Component_GetComponentInChildren(void *self, void *type, bool includeInactive, void *mi);
void *GameObject_GetComponentsInternal(void *self, void *type, bool useSearchTypeAsArrayReturnType,
                                       bool recursive, bool includeInactive, bool reverse, void *resultList, void *mi);
void GameObject_SetActive(void *self, bool value, void *mi);
void Behaviour_set_enabled(void *self, bool value, void *mi);
void *Transform_get_parent(void *self, void *mi);
void *Transform_Find(void *self, void *name, void *mi);
void Animator_SetInteger(void *self, int id, int value, void *mi);
void Animator_SetTrigger(void *self, int id, void *mi);
int Random_Range(int minInclusive, int maxExclusive, void *mi);
void UnitArmIK_EnableIK(void *self, bool instant, void *mi);
void UnitArmIK_DisableIK(void *self, void *mi);
void Rope_StartAnimation(void *self, float startOffset, void *mi);
void Rope_StopAnimation(void *self, void *mi);
void Angler_ShowAiming(void *self, int side, bool isValidAimRange, float degree, void *mi);
void Angler_ShowAimingFromDirection(void *self, int side, Vector2 firingDir, void *mi);
void Angler_RelaxToIdle(void *self, void *mi);
bool Projectile_AimCancelOnReturn(void *mi);
void Swapper_SetAlternative(void *self, bool active, void *mi);
void UnitVisual_SetOutlineActive(void *self, bool active, void *mi);

/* The game's own UnitVisual methods (stubs.S). */
void orig_Init(void *self, void *agent, void *mi);
void orig_StartTraining(void *self, void *mi);
void orig_StopTraining(void *self, void *mi);
void orig_StartIdle(void *self, void *mi);
void orig_StartInAirAnimation(void *self, void *mi);

enum { ANGLER, ARM_IK, JUMP_ROPE, SPRITE_SWAPPER, PROJECTILE_CONTROLLER, SPRITE_RENDERER };

/* Looked up on each use: the code has nowhere to keep it, and these calls are cheap. */
static void *klass(int which) {
    const char *assembly = "CastleClashers.Game", *namespaze = "", *name;
    switch (which) {
    case ANGLER: name = "UnitAngler"; break;
    case ARM_IK: name = "UnitArmIK"; break;
    case JUMP_ROPE: name = "LineRendererJumpRopeAnimator"; break;
    case SPRITE_SWAPPER: namespaze = "CastleClashers.Core"; name = "LegacySpriteSwapper"; break;
    case PROJECTILE_CONTROLLER: name = "ProjectileController"; break;
    default: assembly = "UnityEngine.CoreModule"; namespaze = "UnityEngine"; name = "SpriteRenderer"; break;
    }
    void *a = il2cpp_domain_assembly_open(il2cpp_domain_get(), assembly);
    return a ? il2cpp_class_from_name(il2cpp_assembly_get_image(a), namespaze, name) : 0;
}

static void *type_of(int which) {
    void *k = klass(which);
    return k ? il2cpp_type_get_object(il2cpp_class_get_type(k)) : 0;
}

#define FIELD(o, type, offset) (*(type *)((u8 *)(o) + (offset)))

static bool alive(void *o) { return o && FIELD(o, void *, OBJECT_CACHED_PTR); }

/* The unit's one component of a kind, switched off or not. */
static void *find(void *visual, int which) {
    void *type = type_of(which);
    void *c = type && alive(visual) ? Component_GetComponentInChildren(visual, type, 1, 0) : 0;
    return alive(c) ? c : 0;
}

/* Whether the unit wears a 1.16.2 rig: only those have a UnitAngler. Asked once per unit. */
bool is_legacy(u8 *visual) {
    if (!visual) return 0;
    if (!visual[UV_KIND]) visual[UV_KIND] = find(visual, ANGLER) ? 2 : 1;
    return visual[UV_KIND] == 2;
}

static void *animator(void *visual) {
    void *a = FIELD(visual, void *, UV_ANIMATOR);
    return alive(a) ? a : 0;
}

static void set_active(void *component, bool active) {
    void *go = Component_get_gameObject(component, 0);
    if (alive(go)) GameObject_SetActive(go, active, 0);
}

/* UnitAnimationManager: the 1.16.2 controller picks its state from StateIndex on ChangeState. */
static void change_state(void *visual, int index) {
    void *a = animator(visual);
    if (!a) return;
    Animator_SetInteger(a, HASH_StateIndex, index, 0);
    Animator_SetTrigger(a, HASH_ChangeState, 0);
}

static void enable_ik(void *visual, bool instant) {
    void *ik = find(visual, ARM_IK);
    if (ik) UnitArmIK_EnableIK(ik, instant, 0);
}

static void disable_ik(void *visual) {
    void *ik = find(visual, ARM_IK);
    if (ik) UnitArmIK_DisableIK(ik, 0);
}

static void idle(void *visual) {
    change_state(visual, 20);
    enable_ik(visual, 0);
}

/* The cannon, which training puts away. Every 1.16.2 rig has it at this path. */
static void set_cannon_active(void *visual, bool active) {
    void *angler = find(visual, ANGLER);
    void *holder = angler ? FIELD(angler, void *, ANGLER_GUN_HOLDER) : 0;
    if (!alive(holder)) return;
    void *cannon = Transform_Find(holder, il2cpp_string_new("WreckingBaller Gun Variant (1)/Cannon"), 0);
    if (alive(cannon)) set_active(cannon, active);
}

void legacy_Init(u8 *visual, void *agent, void *mi) {
    orig_Init(visual, agent, mi);
    if (visual[UV_ANIMATION_STARTED]) return;
    visual[UV_ANIMATION_STARTED] = 1;
    idle(visual);
    enable_ik(visual, 1);
}

/* The game's parameters mean nothing to the 1.16.2 controller. */
void legacy_SetState(void) {}
void legacy_TriggerState(void) {}

void legacy_OnSelect(void *visual, bool instantWeapon, void *mi) {
    void *a = animator(visual);
    if (a) Animator_SetTrigger(a, HASH_OnSelect, 0);
    UnitVisual_SetOutlineActive(visual, 1, 0);
}

void legacy_OnShoot(void *visual, void *mi) {
    void *a = animator(visual);
    if (a) Animator_SetTrigger(a, HASH_Shoot, 0);
}

void legacy_StartCheer(void *visual, void *mi) {
    disable_ik(visual);
    int cheer = Random_Range(0, 4, 0);
    change_state(visual, cheer);
    if (cheer != 1) enable_ik(visual, 0);
}

void legacy_StartMVPCheer(void *visual, void *mi) {
    disable_ik(visual);
    change_state(visual, 50);
}

/* The game's own part does the camera and the sweat. */
void legacy_StartTraining(void *visual, void *mi) {
    orig_StartTraining(visual, mi);
    change_state(visual, 10);
    void *rope = find(visual, JUMP_ROPE);
    if (rope) {
        set_active(rope, 1);
        Rope_StartAnimation(rope, FIELD(rope, float, ROPE_DEBUG_START_OFFSET), 0);
    }
    set_cannon_active(visual, 0);
    disable_ik(visual);
}

/* The game's own part does the camera and the sweat, and goes idle. */
void legacy_StopTraining(void *visual, void *mi) {
    orig_StopTraining(visual, mi);
    void *rope = find(visual, JUMP_ROPE);
    if (rope) {
        set_active(rope, 0);
        Rope_StopAnimation(rope, 0);
    }
    set_cannon_active(visual, 1);
}

void legacy_StartIdle(void *visual, void *mi) {
    orig_StartIdle(visual, mi);
    idle(visual);
}

void legacy_StartInAirAnimation(void *visual, void *mi) {
    orig_StartInAirAnimation(visual, mi);
    change_state(visual, 11);
    enable_ik(visual, 0);
}

void legacy_DisableVisual(void *visual, void *mi) {
    void *a = animator(visual);
    if (a) Behaviour_set_enabled(a, 0, 0);
    disable_ik(visual);
}

/* 1.16.2 showed nothing on the unit for abilities. */
void legacy_OnAbilityTrigger(void) {}

/* The rig's sprites, which fly apart when the unit dies. The rig's root holds the Animator's object. */
void *legacy_GetExplosionParts(void *visual, void *mi) {
    void *a = animator(visual);
    void *hips = a ? Component_get_transform(a, 0) : 0;
    void *root = alive(hips) ? Transform_get_parent(hips, 0) : 0;
    void *go = alive(root) ? Component_get_gameObject(root, 0) : 0;
    void *type = alive(go) ? type_of(SPRITE_RENDERER) : 0;
    return type ? GameObject_GetComponentsInternal(go, type, 1, 1, 0, 0, 0, 0) : 0;
}

/* No death animation: the unit explodes (GetExplosionParts). */
bool legacy_TryPlayDeath(void *visual, void *mi) {
    UnitVisual_SetOutlineActive(visual, 0, 0);
    return 0;
}

void legacy_ShowAiming(void *visual, int side, bool isValidAimRange, float degree, void *mi) {
    void *angler = find(visual, ANGLER);
    if (angler) Angler_ShowAiming(angler, side, isValidAimRange, degree, 0);
}

void legacy_ShowAimingFromDirection(void *visual, int side, Vector2 firingDir, void *mi) {
    void *angler = find(visual, ANGLER);
    if (angler) Angler_ShowAimingFromDirection(angler, side, firingDir, 0);
}

void legacy_StopAiming(void *visual, void *mi) {
    void *angler = find(visual, ANGLER);
    if (!angler) return;
    void *k = klass(PROJECTILE_CONTROLLER);
    if (k) il2cpp_runtime_class_init(k);
    if (k && Projectile_AimCancelOnReturn(0)) Angler_RelaxToIdle(angler, 0);
    else FIELD(angler, u8, ANGLER_STOP_ANGLING) = 1;
}

/* Wolfie's other form: 1.16.2 swapped sprites instead of models. ModelIndex as the game sets it. */
void legacy_SetAlternativeModel(void *visual, int index, void *mi) {
    void *models = FIELD(visual, void *, UV_ALTERNATE_MODELS);
    long count = models ? FIELD(models, long, ARRAY_LENGTH) : 0;
    bool alternative = index >= 1 && index <= count;
    FIELD(visual, int, UV_MODEL_INDEX) = alternative ? index : 0;

    void *type = type_of(SPRITE_SWAPPER);
    void *go = type && alive(visual) ? Component_get_gameObject(visual, 0) : 0;
    void *swappers = alive(go) ? GameObject_GetComponentsInternal(go, type, 1, 1, 0, 0, 0, 0) : 0;
    long n = swappers ? FIELD(swappers, long, ARRAY_LENGTH) : 0;
    for (long i = 0; i < n; i++) {
        void *s = ((void **)((u8 *)swappers + ARRAY_DATA))[i];
        if (alive(s)) Swapper_SetAlternative(s, alternative, 0);
    }
}
