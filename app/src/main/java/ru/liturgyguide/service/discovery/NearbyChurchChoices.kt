package ru.liturgyguide.service.discovery

import ru.liturgyguide.model.Parish

/** A local row still selects its original record. Never manufacture a map ID for a personal pin. */
internal data class NearbyChurchChoice(
    val place: DiscoveredChurch?,
    val saved: Parish?,
    val distanceMeters: Double
) {
    val id get() = place?.id ?: requireNotNull(saved).id
    val title get() = place?.name ?: requireNotNull(saved).shortName
}

/** Use the actual foreground fix once. Retain the ordering and distances, never the phone point.
 * The order of ties stays stable, including for different buildings with identical map centres. */
internal fun nearbyChurchChoices(center: GeoPoint, radiusMeters: Int, places: List<DiscoveredChurch>,
    saved: List<Parish>): List<NearbyChurchChoice> {
    if (!center.isValid || radiusMeters !in 1..10_000) return emptyList()
    val byId = saved.associateBy { it.id }
    val represented = mutableSetOf<String>()
    val choices = mutableListOf<NearbyChurchChoice>()
    for (place in places.distinctBy { it.id }) {
        val distance = center.distanceMeters(place.center)
        if (distance > radiusMeters) continue
        val existing = KnownChurchIdentity.existingFor(place, byId)
        if (existing != null) represented.add(existing.id)
        choices.add(NearbyChurchChoice(place, existing, distance))
    }
    for (parish in byId.values) {
        if (parish.id in represented) continue
        val point = GeoPoint(parish.latitude ?: continue, parish.longitude ?: continue)
        val distance = center.distanceMeters(point)
        if (distance <= radiusMeters) choices.add(NearbyChurchChoice(null, parish, distance))
    }
    return choices.sortedBy { it.distanceMeters }
}
