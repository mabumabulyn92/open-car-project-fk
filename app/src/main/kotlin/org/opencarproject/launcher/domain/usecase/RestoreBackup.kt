package org.opencarproject.launcher.domain.usecase

import org.opencarproject.launcher.core.model.CatalogItemKind
import org.opencarproject.launcher.core.model.LayoutDefinition
import org.opencarproject.launcher.core.pure.Backup
import org.opencarproject.launcher.domain.repository.LayoutRepository
import org.opencarproject.launcher.domain.repository.SettingsRepository
import org.opencarproject.launcher.domain.repository.WidgetHostGateway

/**
 * Replaces the home screen and the settings with those of a backup.
 *
 * A system widget's `appWidgetId` only exists on the installation that allocated it: the ones that
 * are still ours are kept, the rest are bound again, and those the system wants to ask the user
 * about stay in their place without a widget until they are tapped (see [RebindWidget]).
 */
class RestoreBackup(
    private val host: WidgetHostGateway,
    private val layoutRepository: LayoutRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(backup: Backup, current: LayoutDefinition, device: String): LayoutDefinition {
        val items = backup.layout.items.mapIndexed { index, item ->
            when {
                item.kind != CatalogItemKind.WIDGET || host.isBound(item.widgetId, item.componentKey) -> item
                else -> host.bindNew(item.componentKey)?.let { item.withWidget(it) }
                    ?: item.copy(id = "widget-pending-$index", widgetId = -1)
            }
        }
        val kept = items.map { it.widgetId }.toSet()
        val replaced = current.items.filter { it.kind == CatalogItemKind.WIDGET && it.widgetId >= 0 && it.widgetId !in kept }
        val restored = backup.layout.copy(
            items = items,
            // Freed on the next start: until then, undoing the restore gets them back as they were.
            removedWidgetIds = (current.removedWidgetIds + replaced.map { it.widgetId } - kept).distinct(),
        )
        layoutRepository.saveLayout(restored)
        // Last: a different language or zoom restarts the screen.
        settingsRepository.updateSettings { backup.settingsFor(device, it) }
        return restored
    }
}
