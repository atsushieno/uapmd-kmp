package dev.atsushieno.uapmd.cmp

import dev.atsushieno.uapmd.AppModel

/** uapmd-app autosaves on Android only. */
internal actual fun createAutosave(model: AppModel): Autosave? = null
