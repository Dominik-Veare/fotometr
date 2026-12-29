package cz.fotometr.app.domain.model

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

@Serializable
/** Localised names live in `ui/common/Labels.kt`. */
enum class DisplayUnit(val suffix: String) {
    METERS("m"),
    CENTIMETERS("cm"),
    MILLIMETERS("mm")
}

@Serializable
enum class WallElementType(
    /** Connection of electricity, water or gas: a small frame placed by its centre. */
    val isOutlet: Boolean = false
) {
    DOOR,
    WINDOW,
    RADIATOR,
    NICHE,
    CUSTOM,
    SOCKET(isOutlet = true),
    SWITCH(isOutlet = true),
    WATER(isOutlet = true),
    DRAIN(isOutlet = true),
    GAS(isOutlet = true)
}

@Serializable
enum class DoorSwing {
    INWARD_LEFT,
    INWARD_RIGHT,
    OUTWARD_LEFT,
    OUTWARD_RIGHT,
    SLIDING
}

@Serializable
enum class PillarShape {
    RECTANGULAR,
    CIRCULAR
}

/**
 * 2D point in millimeters (mm).
 * Coordinate system: +X right, +Y down (standard 2D screen/plan convention; DXF flips Y automatically).
 */
@Serializable
data class Point2D(
    val xMm: Double,
    val yMm: Double
)

/**
 * Element anchored to a specific wall (referenced by [wallIndex] in [Room.vertices]).
 * Wall i connects vertices[i] -> vertices[(i + 1) % vertices.size].
 */
@Serializable
data class WallElement(
    val id: String = UUID.randomUUID().toString(),
    val wallIndex: Int,
    val type: WallElementType,
    val label: String = "",
    /** Distance from wall start vertex to element start, in mm. */
    val offsetFromStartMm: Int,
    /** Width along the wall, in mm. */
    val widthMm: Int,
    /** Height of the element, in mm. */
    val heightMm: Int,
    /** Distance from floor to bottom of element (sill height for windows, 0 for doors/floor niches), in mm. */
    val elevationMm: Int = 0,
    /** Depth into wall (used for NICHE) or protrusion (used for RADIATOR), in mm. */
    val depthMm: Int = 0,
    /** Swing direction when [type] == [WallElementType.DOOR]. */
    val doorSwing: DoorSwing = DoorSwing.INWARD_LEFT,
    /** Optional ID of a paired door in another room (shared door between two snapped rooms). */
    val linkedElementId: String? = null,
    /** Number of outlets side by side in one frame, see [WallElementType.isOutlet]. */
    val count: Int = 1
) {
    val centerOffsetMm: Int get() = offsetFromStartMm + widthMm / 2
    val centerHeightMm: Int get() = elevationMm + heightMm / 2
}

/**
 * Freestanding interior element inside a room (e.g. structural pillar/column).
 */
@Serializable
data class InteriorElement(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Sloup",
    val shape: PillarShape = PillarShape.RECTANGULAR,
    /** Center position in room-local coordinates, in mm. */
    val center: Point2D,
    /** Width (or diameter for CIRCULAR), in mm. */
    val widthMm: Int = 300,
    /** Depth (ignored for CIRCULAR), in mm. */
    val depthMm: Int = 300,
    val rotationDeg: Double = 0.0
)

/** Photo taken in a room, stored under [fileName] in the app's private photo folder. */
@Serializable
data class RoomPhoto(
    val fileName: String,
    /** The wall it shows, null for a photo of the whole room. */
    val wallIndex: Int? = null
)

/**
 * A single measured room. Vertices represent the inner face of walls (světlé rozměry) in mm.
 */
@Serializable
data class Room(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** Closed polygon vertices in room-local coordinates (mm), ordered clockwise or counter-clockwise. */
    val vertices: List<Point2D>,
    /** Ceiling height in mm (default 2500 mm = 2.50 m). */
    val ceilingHeightMm: Int = 2500,
    /** Per-wall thickness in mm (indexed by wallIndex; defaults to 400 mm nosná zeď if absent). */
    val wallThicknessMm: Map<Int, Int> = emptyMap(),
    val wallElements: List<WallElement> = emptyList(),
    val interiorElements: List<InteriorElement> = emptyList(),
    /** Position & rotation of this room inside the apartment 2D canvas (mm / degrees). */
    val offsetXMm: Double = 0.0,
    val offsetYMm: Double = 0.0,
    val rotationDeg: Double = 0.0,
    /** Free-text note from the survey (shown in the room editor and printed in the PDF). */
    val note: String = "",
    /** The only photo in projects saved before [photos] existed, moved there when they are loaded. */
    val photoFileName: String? = null,
    val photos: List<RoomPhoto> = emptyList()
) {
    fun thicknessForWall(wallIndex: Int): Int = wallThicknessMm[wallIndex] ?: DEFAULT_WALL_THICKNESS_MM

    /** The same room with one thickness of all its walls. */
    fun withWallThickness(thicknessMm: Int): Room = copy(
        wallThicknessMm = if (thicknessMm == DEFAULT_WALL_THICKNESS_MM) emptyMap() else vertices.indices.associateWith { thicknessMm }
    )

    companion object {
        const val DEFAULT_WALL_THICKNESS_MM = 400
    }
}

/** Who and where the project is measured for, printed in the header of the PDF. */
@Serializable
data class JobInfo(
    val client: String = "",
    val address: String = "",
    /** Day of the measuring as days since 1970-01-01; null prints the day of the export. */
    val dateEpochDay: Long? = null,
    val note: String = ""
) {
    val dateText: String? get() = dateEpochDay?.let { LocalDate.ofEpochDay(it).format(DATE_FORMAT) }

    companion object {
        private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    }
}

/**
 * An apartment / building project containing multiple rooms.
 */
@Serializable
data class Apartment(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val rooms: List<Room> = emptyList(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val job: JobInfo = JobInfo()
)
