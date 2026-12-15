/* One segment at BLOB_BASE (from the game version's header), header first. Nothing may need relocating. */
SECTIONS {
    . = BLOB_BASE;
    .text : {
        KEEP(*(.text.header))
        *(.text .text.*)
        *(.rodata .rodata.*)
    }
    /DISCARD/ : { *(.comment) *(.note*) *(.eh_frame*) }
}
