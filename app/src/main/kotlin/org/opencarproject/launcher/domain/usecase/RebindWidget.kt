package org.opencarproject.launcher.domain.usecase

import org.opencarproject.launcher.core.model.CatalogItemKind
import org.opencarproject.launcher.core.model.LayoutDefinition
import org.opencarproject.launcher.core.model.PlacedItem
import org.opencarproject.launcher.domain.repository.LayoutRepository
import org.opencarproject.launcher.domain.repository.WidgetHostGateway

/** Gives a widget card restored from a backup its widget back, in the same place and size. */
class RebindWidget(
    private val host: WidgetHostGateway,
    private val layoutRepository: LayoutRepository,
) {
    suspend operator fun invoke(current: LayoutDefinition, item: PlacedItem): AddItemResult {
        val id = host.allocateAppWidgetId()
        return when (runCatching { host.bindWidgetIfAllowed(id, item.componentKey) }.getOrNull()) {
            true -> AddItemResult.Success(attach(current, item.id, id))
            false -> AddItemResult.NeedsWidgetPick(id, item.componentKey)
            null -> {
                host.deleteWidget(id)
                AddItemResult.Unavailable
            }
        }
    }

    /** Puts the already bound [appWidgetId] in the card [itemId]. */
    suspend fun attach(current: LayoutDefinition, itemId: String, appWidgetId: Int): LayoutDefinition {
        val updated = current.copy(items = current.items.map { if (it.id == itemId) it.withWidget(appWidgetId) else it })
        layoutRepository.saveLayout(updated)
        return updated
    }
}

/** A new widget of [provider], or null if the system has to ask the user or its app is gone. */
internal fun WidgetHostGateway.bindNew(provider: String): Int? {
    val id = allocateAppWidgetId()
    if (runCatching { bindWidgetIfAllowed(id, provider) }.getOrDefault(false)) return id
    deleteWidget(id)
    return null
}

internal fun PlacedItem.withWidget(appWidgetId: Int): PlacedItem =
    copy(id = PlacedItem.identity(CatalogItemKind.WIDGET, componentKey, appWidgetId), widgetId = appWidgetId)
