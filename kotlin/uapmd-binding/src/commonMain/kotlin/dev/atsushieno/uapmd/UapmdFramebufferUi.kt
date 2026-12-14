package dev.atsushieno.uapmd

/**
 * A plugin editor that is a pixel buffer rather than a view.
 *
 * Some formats have no window to embed: JSFX draws its editor itself and expects input
 * back. A host asks for the size, copies out frames, hands in input, and answers the
 * three services below while the editor is on screen. What it draws with is its own
 * business, and nothing here is specific to any format.
 *
 * Obtained from [PluginInstance.framebufferUi], which is null for every plugin whose
 * editor is a native window and for every plugin with no editor at all.
 */
interface FramebufferUi {
    /** The size the plugin would like, or null when it has no opinion and the host picks. */
    val preferredSize: FramebufferSize?

    /** Tells the plugin how large a surface it is drawing into, and at what scale. */
    fun setSurfaceSize(width: Int, height: Int, scaleFactor: Double)

    /**
     * Describes the frame that would be copied now, without copying it. Null before the
     * plugin has drawn anything. Compare [FramebufferFrameInfo.serial] against the last
     * frame drawn to decide whether [copyFrame] is worth calling at all.
     */
    fun frameInfo(): FramebufferFrameInfo?

    /**
     * Copies the most recent frame into [destination], one row every [destinationStride]
     * bytes, and describes what was copied. Null when the plugin has not drawn yet or
     * [destination] is too small.
     */
    fun copyFrame(destination: ByteArray, destinationStride: Int): FramebufferFrameInfo?

    /** Hands the plugin everything that has happened since the last call. */
    fun deliverInput(input: FramebufferInput, keys: List<FramebufferKeyEvent> = emptyList())

    /** Whether the editor is on screen. A plugin that is not displayed stops drawing. */
    fun setDisplayed(displayed: Boolean)

    /**
     * Installs the services the plugin needs while displayed, or null to uninstall.
     * A host must uninstall before it stops drawing.
     */
    fun setHost(host: FramebufferUiHost?)
}

/** Services a displayed plugin asks of whoever is showing it. */
interface FramebufferUiHost {
    /**
     * Opens a menu at a position in framebuffer pixels and returns immediately. The
     * plugin waits on its own thread, so this must not block.
     *
     * [complete] must be called exactly once, with the id of the chosen item or 0 when
     * the user dismissed it. A host that cannot show a menu still has to answer with 0
     * rather than drop the request, or the plugin waits for ever.
     */
    fun requestMenu(items: List<FramebufferMenuItem>, x: Int, y: Int, complete: (Int) -> Unit)

    /** Asks for a mouse cursor shape, a [FramebufferCursor] value. */
    fun setCursor(cursor: Int)

    /** The path of a file dropped on the plugin, or null. Index -1 means forget them. */
    fun droppedFile(index: Int): String?
}

data class FramebufferSize(val width: Int, val height: Int)

object FramebufferPixelFormat {
    /** Byte order in memory: B, G, R, A. What JSFX draws, and what Skia calls BGRA_8888. */
    const val BGRA8: Int = 0
    const val RGBA8: Int = 1
}

data class FramebufferFrameInfo(
    val width: Int,
    val height: Int,
    /** Distance in bytes between the start of one row and the next. */
    val strideBytes: Int,
    val format: Int,
    /** Increases every time the plugin draws. */
    val serial: Long
)

/** Bits of [FramebufferInput.modifiers] and [FramebufferKeyEvent.modifiers]. */
object FramebufferModifiers {
    const val SHIFT = 1
    const val CONTROL = 1 shl 1
    const val ALT = 1 shl 2
    const val SUPER = 1 shl 3
}

/** Bits of [FramebufferInput.buttons]. */
object FramebufferButtons {
    const val LEFT = 1
    const val RIGHT = 1 shl 1
    const val MIDDLE = 1 shl 2
}

/** Keys with no character of their own; everything typable arrives as a character. */
object FramebufferKey {
    const val NONE: Int = 0
    const val BACKSPACE: Int = 1
    const val TAB: Int = 2
    const val ENTER: Int = 3
    const val ESCAPE: Int = 4
    const val SPACE: Int = 5
    const val DELETE: Int = 6
    const val LEFT: Int = 7
    const val RIGHT: Int = 8
    const val UP: Int = 9
    const val DOWN: Int = 10
    const val PAGE_UP: Int = 11
    const val PAGE_DOWN: Int = 12
    const val HOME: Int = 13
    const val END: Int = 14
    const val INSERT: Int = 15
    const val F1: Int = 16
    const val F2: Int = 17
    const val F3: Int = 18
    const val F4: Int = 19
    const val F5: Int = 20
    const val F6: Int = 21
    const val F7: Int = 22
    const val F8: Int = 23
    const val F9: Int = 24
    const val F10: Int = 25
    const val F11: Int = 26
    const val F12: Int = 27
}

/**
 * One key press or release. Either [character] carries what was typed, as a Unicode code
 * point, or [key] names a key that has no code point — never both.
 */
data class FramebufferKeyEvent(
    val modifiers: Int = 0,
    val character: Int = 0,
    val key: Int = FramebufferKey.NONE,
    val pressed: Boolean = true
)

/**
 * The pointer state as it is now, plus what else the plugin should know. Keys travel
 * separately because a pointer only has a current position, while presses must not be
 * dropped.
 */
data class FramebufferInput(
    /** In framebuffer pixels, origin at the top left. */
    val pointerX: Int = 0,
    val pointerY: Int = 0,
    val buttons: Int = 0,
    val modifiers: Int = 0,
    /** Scroll since the last call, in steps normalised to ±1.0. */
    val wheel: Double = 0.0,
    val horizontalWheel: Double = 0.0,
    val hasFocus: Boolean = false,
    val visible: Boolean = true,
    val pointerOver: Boolean = false
)

/**
 * One entry of a menu the plugin asked for. The plugin's format builds the menu, so a
 * host never has to know how that format spells one, nor how it numbers ids.
 *
 * A separator carries no label and no id; an entry with [children] is a submenu and its
 * own id is 0.
 */
data class FramebufferMenuItem(
    val label: String = "",
    val id: Int = 0,
    val disabled: Boolean = false,
    val checked: Boolean = false,
    val separator: Boolean = false,
    val children: List<FramebufferMenuItem> = emptyList()
)

/**
 * `uapmd_plugin_hosting::FramebufferCursor` values: cursor shapes in terms every toolkit has.
 * [FramebufferUiHost.setCursor] passes any value through, named here or not.
 */
object FramebufferCursor {
    const val ARROW: Int = 0
    const val IBEAM: Int = 1
    const val CROSSHAIR: Int = 2
    const val HAND: Int = 3
    const val SIZE_HORIZONTAL: Int = 4
    const val SIZE_VERTICAL: Int = 5
    const val SIZE_NESW: Int = 6
    const val SIZE_NWSE: Int = 7
    const val SIZE_ALL: Int = 8
    const val WAIT: Int = 9
    const val NOT_ALLOWED: Int = 10
}
