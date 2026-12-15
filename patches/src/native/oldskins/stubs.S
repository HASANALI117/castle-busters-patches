/*
 * Entry stubs. Each hooked UnitVisual method starts with a branch to its stub. The stub keeps the
 * argument registers, asks is_legacy() whether the unit wears a 1.16.2 rig, and continues either in
 * legacy_<method> (hooks.c) or in the game's own method: its first instruction, moved here, then a
 * branch back. Units with the current design run the game's code unchanged.
 */
/* The patch reads this header: the segment's address and, per hook, where it goes, the
 * instruction it replaces and where its stub is. */
#define ENTRY(name) .quad SITE_##name; .word WORD_##name; .word hook_##name - blob_header

    .section .text.header, "ax"
blob_header:
    .ascii "CBHK"
    .word (hooks_end - hooks_start) / 16
    .quad BLOB_BASE
hooks_start:
    ENTRY(Init)
    ENTRY(SetState)
    ENTRY(TriggerState)
    ENTRY(OnSelect)
    ENTRY(OnShoot)
    ENTRY(StartCheer)
    ENTRY(StartMVPCheer)
    ENTRY(StartTraining)
    ENTRY(StopTraining)
    ENTRY(StartIdle)
    ENTRY(StartInAirAnimation)
    ENTRY(DisableVisual)
    ENTRY(OnAbilityTrigger)
    ENTRY(GetExplosionParts)
    ENTRY(TryPlayDeath)
    ENTRY(ShowAiming)
    ENTRY(ShowAimingFromDirection)
    ENTRY(StopAiming)
    ENTRY(SetAlternativeModel)
hooks_end:

#define STUB(name)                  \
    .p2align 2;                     \
hook_##name:                        \
    stp x29, x30, [sp, #-0xa0]!;    \
    mov x29, sp;                    \
    stp x0, x1, [sp, #0x10];        \
    stp x2, x3, [sp, #0x20];        \
    stp x4, x5, [sp, #0x30];        \
    stp x6, x7, [sp, #0x40];        \
    stp d0, d1, [sp, #0x50];        \
    stp d2, d3, [sp, #0x60];        \
    stp d4, d5, [sp, #0x70];        \
    stp d6, d7, [sp, #0x80];        \
    str x8, [sp, #0x90];            \
    bl is_legacy;                   \
    mov w9, w0;                     \
    ldp x0, x1, [sp, #0x10];        \
    ldp x2, x3, [sp, #0x20];        \
    ldp x4, x5, [sp, #0x30];        \
    ldp x6, x7, [sp, #0x40];        \
    ldp d0, d1, [sp, #0x50];        \
    ldp d2, d3, [sp, #0x60];        \
    ldp d4, d5, [sp, #0x70];        \
    ldp d6, d7, [sp, #0x80];        \
    ldr x8, [sp, #0x90];            \
    ldp x29, x30, [sp], #0xa0;      \
    cbnz w9, legacy_##name;         \
    .global orig_##name;            \
orig_##name:

/* The game's method: its moved first instruction, then the rest of it. */
#define HOOK(name) STUB(name) .word WORD_##name; b site_##name + 4

    .text
    HOOK(Init)
    HOOK(SetState)
    HOOK(TriggerState)
    HOOK(OnSelect)
    HOOK(OnShoot)
    HOOK(StartCheer)
    /* StartMVPCheer is one branch to StartCheer, which only works where it was. */
    STUB(StartMVPCheer) b site_StartCheer
    HOOK(StartTraining)
    HOOK(StopTraining)
    HOOK(StartIdle)
    HOOK(StartInAirAnimation)
    HOOK(DisableVisual)
    HOOK(OnAbilityTrigger)
    HOOK(GetExplosionParts)
    HOOK(TryPlayDeath)
    HOOK(ShowAiming)
    HOOK(ShowAimingFromDirection)
    HOOK(StopAiming)
    HOOK(SetAlternativeModel)
