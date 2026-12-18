package cricket.player.auction.data.local

import android.content.Context
import android.content.SharedPreferences

class DeviceTournamentManager(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("cricket_device_tournaments_prefs", Context.MODE_PRIVATE)

    fun getMyTournamentIds(): Set<String> {
        val set = prefs.getStringSet("my_tournament_ids", null)
        return set?.toSet() ?: emptySet()
    }

    fun addTournament(tournamentId: String, role: String = "ADMIN") {
        if (tournamentId.isBlank()) return
        val current = getMyTournamentIds().toMutableSet()
        current.add(tournamentId)
        prefs.edit()
            .putStringSet("my_tournament_ids", current)
            .putString("role_$tournamentId", role)
            .apply()
    }

    fun removeTournament(tournamentId: String) {
        val current = getMyTournamentIds().toMutableSet()
        current.remove(tournamentId)
        prefs.edit()
            .putStringSet("my_tournament_ids", current)
            .remove("role_$tournamentId")
            .apply()
    }

    fun getTournamentRole(tournamentId: String): String {
        return prefs.getString("role_$tournamentId", "ADMIN") ?: "ADMIN"
    }

    fun hasTournament(tournamentId: String): Boolean {
        return getMyTournamentIds().contains(tournamentId)
    }

    fun isMasterAdminMode(): Boolean {
        return prefs.getBoolean("is_master_admin_mode", false)
    }

    fun setMasterAdminMode(enabled: Boolean) {
        prefs.edit().putBoolean("is_master_admin_mode", enabled).apply()
    }

    fun isHideDemoData(): Boolean {
        return prefs.getBoolean("hide_demo_data", false)
    }

    fun setHideDemoData(hide: Boolean) {
        prefs.edit().putBoolean("hide_demo_data", hide).apply()
    }

    fun isDarkTheme(): Boolean {
        return prefs.getBoolean("is_dark_theme", false)
    }

    fun setDarkTheme(isDark: Boolean) {
        prefs.edit().putBoolean("is_dark_theme", isDark).apply()
    }

    fun getPinnedTournamentIds(): Set<String> {
        return prefs.getStringSet("pinned_tournament_ids", null)?.toSet() ?: emptySet()
    }

    fun togglePinTournament(tournamentId: String): Set<String> {
        val current = getPinnedTournamentIds().toMutableSet()
        if (!current.add(tournamentId)) {
            current.remove(tournamentId)
        }
        prefs.edit().putStringSet("pinned_tournament_ids", current).apply()
        return current
    }

    fun setMyTournaments(tournamentIds: Set<String>, roleMap: Map<String, String> = emptyMap()) {
        val editor = prefs.edit()
        editor.putStringSet("my_tournament_ids", tournamentIds)
        roleMap.forEach { (tId, role) ->
            editor.putString("role_$tId", role)
        }
        editor.apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }
}

