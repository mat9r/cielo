package it.cielo.meteo.background

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import it.cielo.meteo.MainActivity
import it.cielo.meteo.R
import it.cielo.meteo.data.Place

/** Tenendo premuta l'icona di Cielo: il radar e i primi preferiti. */
object Shortcuts {
    const val EXTRA_MAP = "mappa"
    private const val MAP = "radar"
    private const val PLACES = 3

    fun update(ctx: Context, favorites: List<Place>) {
        // Alcuni telefoni limitano o non hanno le scorciatoie: l'app deve funzionare lo stesso.
        runCatching {
            val map = ShortcutInfoCompat.Builder(ctx, MAP).setShortLabel("Radar").setLongLabel("Radar e mappe").setRank(0)
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.shortcut_map)).setIntent(open(ctx).putExtra(EXTRA_MAP, true)).build()
            val places = favorites.take(PLACES).mapIndexed { i, p ->
                ShortcutInfoCompat.Builder(ctx, id(p)).setShortLabel(p.name).setLongLabel(p.name).setRank(i + 1)
                    .setIcon(IconCompat.createWithResource(ctx, R.drawable.shortcut_place)).setIntent(open(ctx).putExtra(Notifications.EXTRA_PLACE, p.key)).build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(ctx, listOf(map) + places)
            // Quelle messe sulla schermata Home restano anche quando la località non è più tra i preferiti: lì si spiega perché.
            val pinned = ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_PINNED).filter { it.id != MAP }
            val saved = favorites.map(::id).toSet()
            val (alive, gone) = pinned.partition { it.id in saved }
            if (gone.isNotEmpty()) ShortcutManagerCompat.disableShortcuts(ctx, gone.map { it.id }, "Non è più tra i preferiti di Cielo")
            if (alive.any { !it.isEnabled }) ShortcutManagerCompat.enableShortcuts(ctx, alive.filter { !it.isEnabled })
        }
    }

    private fun id(p: Place) = "luogo_${p.key}"
    private fun open(ctx: Context) = Intent(Intent.ACTION_VIEW, null, ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
