/*
 * Castle Busters 1.24.0, lib/arm64-v8a/libil2cpp.so: where the hooks go and what they call.
 * Addresses are virtual addresses in the library. Field offsets are from the game's metadata.
 * The buildOldSkinsHooks task includes this before each source file.
 */

/* The hooks' segment, above every other segment of the library. */
#define BLOB_BASE 0x0B774000

/* UnitVisual methods: entry address and the instruction there, which the patch checks. */
#define SITE_Init                    0x052D9708
#define WORD_Init                    0xA9BF4FFE
#define SITE_SetState                0x052D9D54
#define WORD_SetState                0x39448408
#define SITE_TriggerState            0x052D9DAC
#define WORD_TriggerState            0x39448408
#define SITE_OnSelect                0x052D9DD0
#define WORD_OnSelect                0xA9BE57FE
#define SITE_OnShoot                 0x052D9EC4
#define WORD_OnShoot                 0xA9BE57FE
#define SITE_StartCheer              0x052D9F24
#define WORD_StartCheer              0xA9BE57FE
#define SITE_StartMVPCheer           0x052D9F90
#define WORD_StartMVPCheer           0x17FFFFE5 /* b StartCheer */
#define SITE_StartTraining           0x052D9F94
#define WORD_StartTraining           0xF81D0FFE
#define SITE_StopTraining            0x052DA1A8
#define WORD_StopTraining            0xF81D0FFE
#define SITE_StartIdle               0x052DA264
#define WORD_StartIdle               0xA9BE57FE
#define SITE_StartInAirAnimation     0x052DA2DC
#define WORD_StartInAirAnimation     0x52800021
#define SITE_DisableVisual           0x052DA2E4
#define WORD_DisableVisual           0xD65F03C0
#define SITE_OnAbilityTrigger        0x052DA2E8
#define WORD_OnAbilityTrigger        0xD10243FF
#define SITE_GetExplosionParts       0x052DAC88
#define WORD_GetExplosionParts       0xAA1F03E0
#define SITE_TryPlayDeath            0x052DAC90
#define WORD_TryPlayDeath            0xA9BE57FE
#define SITE_ShowAiming              0x052DB184
#define WORD_ShowAiming              0xF9403400
#define SITE_ShowAimingFromDirection 0x052DB1A0
#define WORD_ShowAimingFromDirection 0xF9403400
#define SITE_StopAiming              0x052DB1B8
#define WORD_StopAiming              0xF9403400
#define SITE_SetAlternativeModel     0x052DB1D0
#define WORD_SetAlternativeModel     0xA9BB6FFE

/* Functions the hooks call. */
#define il2cpp_domain_get_addr                 0x04AC8CD0
#define il2cpp_domain_assembly_open_addr       0x04AC8CD4
#define il2cpp_assembly_get_image_addr         0x04AC87D4
#define il2cpp_class_from_name_addr            0x04AC880C
#define il2cpp_class_get_type_addr             0x04AC88B4
#define il2cpp_type_get_object_addr            0x04AC9180
#define il2cpp_runtime_class_init_addr         0x04AC90F8
#define il2cpp_string_new_addr                 0x04AC9110
#define Component_get_transform_addr           0x09E263A4
#define Component_get_gameObject_addr          0x09E26474
#define Component_GetComponentInChildren_addr  0x09E267A4 /* (Type, bool includeInactive) */
#define GameObject_GetComponentsInternal_addr  0x09E29840
#define GameObject_SetActive_addr              0x09E2AF18
#define Behaviour_set_enabled_addr             0x09E25B98
#define Transform_get_parent_addr              0x09E3BFB0
#define Transform_Find_addr                    0x09E3FEE4
#define Animator_SetInteger_addr               0x09D8C900 /* (int id, int value) */
#define Animator_SetTrigger_addr               0x09D8CB34 /* (int id) */
#define Random_Range_addr                      0x09E1FA30 /* (int, int) */
#define UnitArmIK_EnableIK_addr                0x05074D38
#define UnitArmIK_DisableIK_addr               0x05074E84
#define Rope_StartAnimation_addr               0x05072BC8 /* (float startOffset) */
#define Rope_StopAnimation_addr                0x05072CDC
#define Angler_ShowAiming_addr                 0x0500A6EC
#define Angler_ShowAimingFromDirection_addr    0x0500AFD0
#define Angler_RelaxToIdle_addr                0x0500B08C
#define Projectile_AimCancelOnReturn_addr      0x04F5ECF0 /* static bool get_AimCancelOnReturnEnabled */
#define Swapper_SetAlternative_addr            0x052D5548
#define UnitVisual_SetOutlineActive_addr       0x052D951C

/* Fields. */
#define OBJECT_CACHED_PTR       0x10  /* UnityEngine.Object.m_CachedPtr: 0 once destroyed */
#define ARRAY_LENGTH            0x18
#define ARRAY_DATA              0x20
#define UV_ALTERNATE_MODELS     0x78
#define UV_ANIMATOR             0xC8
#define UV_MODEL_INDEX          0x130
/* Padding between UnitVisual._isVanished (0x121) and _normalMat (0x128): no field uses it. */
#define UV_KIND                 0x122 /* 0 unknown, 1 current design, 2 old design */
#define UV_ANIMATION_STARTED    0x123
#define ANGLER_STOP_ANGLING     0x54
#define ANGLER_GUN_HOLDER       0x58
#define ROPE_DEBUG_START_OFFSET 0xB0

/* Animator.StringToHash (CRC-32) of the 1.16.2 controller's parameters. */
#define HASH_StateIndex  (-953568760)  /* 0xC729B208 */
#define HASH_ChangeState (-633582712)  /* 0xDA3C4B88 */
#define HASH_OnSelect    (-1282771259) /* 0xB38A76C5 */
#define HASH_Shoot       (-1316629574) /* 0xB185D3BA */
