package cz.fotometr.app.domain.geometry

/** Lengths in mm that make sense for each kind of input. */
object LengthLimits {
    val WALL = 100..50_000
    val ROOM_SIDE = 300..50_000
    val CEILING = 1_200..10_000
    val WALL_THICKNESS = 50..1_000
    val ELEMENT_WIDTH = 50..10_000
    val ELEMENT_HEIGHT = 50..5_000
    val ELEVATION = 0..4_000
    val OUTLET_HEIGHT = 40..4_000
    val DEPTH = 0..2_000
    val PILLAR = 50..3_000
}
