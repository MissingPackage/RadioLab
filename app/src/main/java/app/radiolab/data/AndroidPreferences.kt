package app.radiolab.data

import android.content.Context
import app.radiolab.ui.Preferences

/** Settings in the app's private storage. */
class AndroidPreferences(context: Context) : Preferences {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    override fun get(key: String): String? = store.getString(key, null)
    override fun set(key: String, value: String?) = store.edit().putString(key, value).apply()
}
