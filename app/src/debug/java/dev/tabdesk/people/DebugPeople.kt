package dev.tabdesk.people

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug builds only: shows the Pixel Person item a state, as if DroidACP's people link had sent it, for trying the item
 * without DroidACP's release build. From adb:
 * `am broadcast -a dev.tabdesk.debug.PEOPLE -n dev.tabdesk/.people.DebugPeople --es json '{"v":1,...}' [--es reach NOT_RUNNING]`.
 * The next start of the home screen binds for real again.
 */
class DebugPeople : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reach = intent.getStringExtra("reach")?.let { r -> Reach.entries.firstOrNull { it.name == r } } ?: Reach.CONNECTED
        PeopleLink.debugShow(reach, intent.getStringExtra("json"))
    }
}
