package cz.fotometr.app.ui.icons

/**
 * Raw geometry of one Fotometr icon on a 24×24 grid.
 *
 * [strokes] are SVG path strings drawn as outlines ([FotometrIconData.STROKE_WIDTH], round caps
 * and joins, no fill); [fills] are SVG path strings drawn solid (the single small accent of an
 * icon – a dot, a keyhole…). Pure Kotlin so the same data feeds Compose and the JVM render test.
 */
data class IconSpec(
    val name: String,
    val strokes: List<String>,
    val fills: List<String> = emptyList()
)

/**
 * The Fotometr icon set: outline icons, 1.75 px stroke, 2 px padding (live area 20×20),
 * 2.5 px corner radius echoing the rounded viewfinder brackets of the brand mark.
 */
object FotometrIconData {

    const val VIEWPORT = 24f
    const val STROKE_WIDTH = 1.75f

    // ---- path helpers -------------------------------------------------------------------

    private fun n(v: Double): String {
        val rounded = Math.round(v * 100.0) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    /** Rounded rectangle outline. */
    private fun rr(x1: Double, y1: Double, x2: Double, y2: Double, r: Double = 2.5): String =
        "M${n(x1 + r)} ${n(y1)}H${n(x2 - r)}A${n(r)} ${n(r)} 0 0 1 ${n(x2)} ${n(y1 + r)}" +
            "V${n(y2 - r)}A${n(r)} ${n(r)} 0 0 1 ${n(x2 - r)} ${n(y2)}" +
            "H${n(x1 + r)}A${n(r)} ${n(r)} 0 0 1 ${n(x1)} ${n(y2 - r)}" +
            "V${n(y1 + r)}A${n(r)} ${n(r)} 0 0 1 ${n(x1 + r)} ${n(y1)}Z"

    /** Full circle. */
    private fun circle(cx: Double, cy: Double, r: Double): String =
        "M${n(cx - r)} ${n(cy)}A${n(r)} ${n(r)} 0 1 0 ${n(cx + r)} ${n(cy)}" +
            "A${n(r)} ${n(r)} 0 1 0 ${n(cx - r)} ${n(cy)}Z"

    /** The four rounded viewfinder brackets of the brand mark. */
    private val brackets = listOf(
        "M3.5 8.5V6A2.5 2.5 0 0 1 6 3.5H8.5",
        "M15.5 3.5H18A2.5 2.5 0 0 1 20.5 6V8.5",
        "M20.5 15.5V18A2.5 2.5 0 0 1 18 20.5H15.5",
        "M8.5 20.5H6A2.5 2.5 0 0 1 3.5 18V15.5"
    )

    // ---- navigation & generic actions -----------------------------------------------------

    val back = IconSpec("back", listOf("M20 12H4", "M10 6L4 12L10 18"))

    val forward = IconSpec("forward", listOf("M4 12H20", "M14 6L20 12L14 18"))

    val undo = IconSpec(
        "undo",
        listOf("M4 9H14.5A5.5 5.5 0 0 1 14.5 20H9", "M8 5L4 9L8 13")
    )

    val add = IconSpec("add", listOf("M12 4.5V19.5", "M4.5 12H19.5"))

    val addElement = IconSpec(
        "addElement",
        listOf(rr(3.0, 3.0, 21.0, 21.0, 3.0), "M12 8V16", "M8 12H16")
    )

    val edit = IconSpec(
        "edit",
        listOf("M15 4.5L19.5 9L9 19.5L4 20L4.5 15Z", "M12.5 7L17 11.5")
    )

    val more = IconSpec("more", emptyList(), listOf(circle(12.0, 5.5, 1.6), circle(12.0, 12.0, 1.6), circle(12.0, 18.5, 1.6)))

    val delete = IconSpec(
        "delete",
        listOf(
            "M4 7H20",
            "M9 7V5A1.5 1.5 0 0 1 10.5 3.5H13.5A1.5 1.5 0 0 1 15 5V7",
            "M6 7L7 18.5A2 2 0 0 0 9 20.5H15A2 2 0 0 0 17 18.5L18 7",
            "M10 11V16.5",
            "M14 11V16.5"
        )
    )

    val check = IconSpec("check", listOf("M4.5 12.5L9.5 17.5L19.5 6.5"))

    val checkCircle = IconSpec(
        "checkCircle",
        listOf(circle(12.0, 12.0, 9.0), "M8 12.3L11 15.3L16.2 9")
    )

    val close = IconSpec("close", listOf("M6 6L18 18", "M18 6L6 18"))

    val copy = IconSpec(
        "copy",
        listOf(
            rr(9.0, 9.0, 21.0, 21.0),
            "M6 15H5.5A2.5 2.5 0 0 1 3 12.5V5.5A2.5 2.5 0 0 1 5.5 3H12.5A2.5 2.5 0 0 1 15 5.5V6"
        )
    )

    val save = IconSpec(
        "save",
        listOf(
            "M5.5 3H15.5L21 8.5V18.5A2.5 2.5 0 0 1 18.5 21H5.5A2.5 2.5 0 0 1 3 18.5V5.5A2.5 2.5 0 0 1 5.5 3Z",
            "M7.5 21V14.5H16.5V21",
            "M8 3V7.5H14"
        )
    )

    val share = IconSpec(
        "share",
        listOf(
            circle(6.0, 12.0, 2.5),
            circle(17.5, 5.5, 2.5),
            circle(17.5, 18.5, 2.5),
            "M8.2 10.7L15.3 6.8",
            "M8.2 13.3L15.3 17.2"
        )
    )

    val openExternal = IconSpec(
        "openExternal",
        listOf(
            "M11 5H6.5A2.5 2.5 0 0 0 4 7.5V17.5A2.5 2.5 0 0 0 6.5 20H16.5A2.5 2.5 0 0 0 19 17.5V13",
            "M14.5 3.5H20.5V9.5",
            "M20.5 3.5L11.5 12.5"
        )
    )

    val download = IconSpec(
        "download",
        listOf(
            "M12 3.5V15",
            "M7 10.5L12 15.5L17 10.5",
            "M4 15.5V18A2.5 2.5 0 0 0 6.5 20.5H17.5A2.5 2.5 0 0 0 20 18V15.5"
        )
    )

    val settings = IconSpec(
        "settings",
        listOf(
            "M3.5 6H12.5", "M17.5 6H20.5", circle(15.0, 6.0, 2.5),
            "M3.5 12H5.5", "M10.5 12H20.5", circle(8.0, 12.0, 2.5),
            "M3.5 18H11.5", "M16.5 18H20.5", circle(14.0, 18.0, 2.5)
        )
    )

    // ---- status -----------------------------------------------------------------------------

    val info = IconSpec(
        "info",
        listOf(circle(12.0, 12.0, 9.0), "M12 11V16.5"),
        listOf(circle(12.0, 7.75, 1.1))
    )

    val help = IconSpec(
        "help",
        listOf(circle(12.0, 12.0, 9.0), "M9.5 9.5A2.5 2.5 0 1 1 13.2 11.7C12.4 12.2 12 12.7 12 13.7"),
        listOf(circle(12.0, 16.6, 1.1))
    )

    val warning = IconSpec(
        "warning",
        listOf(
            "M10.27 4.6A2 2 0 0 1 13.73 4.6L20.7 16.9A2 2 0 0 1 18.96 19.9H5.04A2 2 0 0 1 3.3 16.9Z",
            "M12 9.5V13.5"
        ),
        listOf(circle(12.0, 16.6, 1.1))
    )

    // ---- project structure --------------------------------------------------------------------

    val home = IconSpec(
        "home",
        listOf(
            "M3.5 11L12 3.5L20.5 11",
            "M5.5 9.5V18.5A2 2 0 0 0 7.5 20.5H16.5A2 2 0 0 0 18.5 18.5V9.5",
            "M10 20.5V15H14V20.5"
        )
    )

    val room = IconSpec(
        "room",
        listOf(
            "M9.5 20.5H5.5A2.5 2.5 0 0 1 3 18V6A2.5 2.5 0 0 1 5.5 3.5H18.5A2.5 2.5 0 0 1 21 6V18A2.5 2.5 0 0 1 18.5 20.5H16.5",
            "M9.5 20.5L14.45 15.55"
        )
    )

    val apartment = IconSpec(
        "apartment",
        listOf(
            rr(3.0, 3.0, 21.0, 21.0),
            "M11 3V8.5",
            "M11 12.5V21",
            "M11 14H16"
        )
    )

    // ---- views ----------------------------------------------------------------------------------

    val arScan = IconSpec(
        "arScan",
        brackets + listOf("M3.5 12H20.5", "M8 12V10", "M12 12V9.5", "M16 12V10")
    )

    val view3d = IconSpec(
        "view3d",
        listOf("M12 3L20 7.5V16.5L12 21L4 16.5V7.5Z", "M4 7.5L12 12L20 7.5", "M12 12V21")
    )

    val view2d = IconSpec(
        "view2d",
        listOf(rr(3.0, 3.0, 21.0, 21.0), "M9 3V21", "M15 3V21", "M3 9H21", "M3 15H21")
    )

    // ---- measuring ----------------------------------------------------------------------------

    val ruler = IconSpec(
        "ruler",
        listOf(rr(2.5, 7.5, 21.5, 16.5, 2.0), "M7 7.5V10.5", "M12 7.5V12", "M17 7.5V10.5")
    )

    val height = IconSpec(
        "height",
        listOf(
            "M5 3.5H19",
            "M5 20.5H19",
            "M12 7V17",
            "M9 9.5L12 6.5L15 9.5",
            "M9 14.5L12 17.5L15 14.5"
        )
    )

    val diagonal = IconSpec(
        "diagonal",
        listOf(
            rr(3.0, 5.0, 21.0, 19.0),
            "M6 16.5L8.4 14.7",
            "M10.8 12.9L13.2 11.1",
            "M15.6 9.3L18 7.5"
        )
    )

    // ---- room elements --------------------------------------------------------------------------

    val door = IconSpec(
        "door",
        listOf(
            "M3 17.5H6.5",
            "M17.5 17.5H21",
            "M6.5 17.5V6.5",
            "M9.35 6.87A11 11 0 0 1 12.49 8.27",
            "M14.28 9.72A11 11 0 0 1 16.3 12.51",
            "M17.13 14.65A11 11 0 0 1 17.5 17.5"
        )
    )

    val window = IconSpec(
        "window",
        listOf(
            "M3 8H21",
            "M3 16H21",
            "M7.5 8V16",
            "M16.5 8V16",
            "M7.5 12H16.5"
        )
    )

    val radiator = IconSpec(
        "radiator",
        listOf(
            rr(3.0, 6.0, 21.0, 17.0),
            "M7.5 6V17",
            "M12 6V17",
            "M16.5 6V17",
            "M6 17V20",
            "M18 17V20"
        )
    )

    val niche = IconSpec(
        "niche",
        listOf("M3 7.5H8.5V14H15.5V7.5H21", "M3 18.5H21")
    )

    val otherElement = IconSpec(
        "otherElement",
        listOf(rr(4.0, 4.0, 20.0, 20.0), "M9 12H15", "M12 9V15")
    )

    val socket = IconSpec(
        "socket",
        listOf(rr(3.0, 3.0, 21.0, 21.0), circle(12.0, 12.0, 5.75)),
        listOf(circle(9.9, 12.6, 1.15), circle(14.1, 12.6, 1.15))
    )

    val switch = IconSpec(
        "switch",
        listOf(rr(3.0, 3.0, 21.0, 21.0), rr(8.0, 6.5, 16.0, 17.5, 1.5), "M8 12H16")
    )

    val water = IconSpec(
        "water",
        listOf("M12 3C15.5 7 18.5 10.4 18.5 14.5A6.5 6.5 0 0 1 5.5 14.5C5.5 10.4 8.5 7 12 3Z", "M12 17.75A3.25 3.25 0 0 0 15.25 14.5")
    )

    val drain = IconSpec(
        "drain",
        listOf("M3.5 4H11.5", "M7.5 4V14.5A3.75 3.75 0 0 0 15 14.5V13A2.5 2.5 0 0 1 17.5 10.5H20.5", "M20.5 7.5V13.5")
    )

    val gas = IconSpec(
        "gas",
        listOf(
            "M12.5 3C13 6.5 18.5 9 18.5 14.5A6.5 6.5 0 0 1 5.5 14.5C5.5 12 6.75 10.25 8.25 9C8.5 10.5 9.25 11.25 10.25 11.5C10 8 10.5 5 12.5 3Z"
        )
    )

    val pillar = IconSpec(
        "pillar",
        listOf(rr(3.0, 3.0, 21.0, 21.0)),
        listOf(rr(12.0, 7.0, 17.0, 12.0, 1.2))
    )

    // ---- canvas tools ---------------------------------------------------------------------------

    val rotate90 = IconSpec(
        "rotate90",
        listOf(
            "M4.5 20A13.5 13.5 0 0 1 18 6.5",
            "M14.5 3L18 6.5L14.5 10",
            "M18 20H12.5",
            "M18 20V14.5"
        )
    )

    val snap = IconSpec(
        "snap",
        listOf(
            "M5 4V12A7 7 0 0 0 19 12V4",
            "M9.5 4V12A2.5 2.5 0 0 0 14.5 12V4",
            "M5 4H9.5",
            "M14.5 4H19",
            "M5 8H9.5",
            "M14.5 8H19"
        )
    )

    val palette = IconSpec(
        "palette",
        listOf(
            "M12 3.5L20.5 8L12 12.5L3.5 8Z",
            "M3.5 12L12 16.5L20.5 12",
            "M3.5 16L12 20.5L20.5 16"
        )
    )

    val focusCenter = IconSpec(
        "focusCenter",
        brackets,
        listOf(circle(12.0, 12.0, 2.0))
    )

    // ---- photos & notes -------------------------------------------------------------------------

    val camera = IconSpec(
        "camera",
        listOf(
            "M5.5 7H7.5L9 4.5H15L16.5 7H18.5A2.5 2.5 0 0 1 21 9.5V17A2.5 2.5 0 0 1 18.5 19.5H5.5A2.5 2.5 0 0 1 3 17V9.5A2.5 2.5 0 0 1 5.5 7Z",
            circle(12.0, 13.0, 3.5)
        )
    )

    val gallery = IconSpec(
        "gallery",
        listOf(rr(3.0, 4.0, 21.0, 20.0), "M3.5 17.5L9 12.5L13 16L16 13.5L20.5 17.5"),
        listOf(circle(8.0, 8.5, 1.6))
    )

    val note = IconSpec(
        "note",
        listOf(
            "M7 3H14.5L19.5 8V18.5A2.5 2.5 0 0 1 17 21H7A2.5 2.5 0 0 1 4.5 18.5V5.5A2.5 2.5 0 0 1 7 3Z",
            "M14.5 3V8H19.5",
            "M8 12.5H16",
            "M8 16.5H13"
        )
    )

    private const val TORCH =
        "M8 8H16V10.5L14 13V19.5A1.5 1.5 0 0 1 12.5 21H11.5A1.5 1.5 0 0 1 10 19.5V13L8 10.5Z"

    val flashOn = IconSpec(
        "flashOn",
        listOf(TORCH, "M12 2.5V4.5", "M6.5 4L7.8 5.6", "M17.5 4L16.2 5.6")
    )

    val flashOff = IconSpec(
        "flashOff",
        listOf(TORCH, "M4.5 4.5L19.5 19.5")
    )

    // ---- linking --------------------------------------------------------------------------------

    val lockOpen = IconSpec(
        "lockOpen",
        listOf(rr(4.5, 10.5, 19.5, 20.5), "M8 10.5V7A4 4 0 0 1 15.5 5.2"),
        listOf(circle(12.0, 15.5, 1.3))
    )

    val link = IconSpec(
        "link",
        listOf(
            "M10 8H7.5A4 4 0 0 0 7.5 16H10",
            "M14 8H16.5A4 4 0 0 1 16.5 16H14",
            "M8.5 12H15.5"
        )
    )

    // ---- data -----------------------------------------------------------------------------------

    val calculate = IconSpec(
        "calculate",
        listOf("M17.5 6V4.5H6.5L12.5 12L6.5 19.5H17.5V18")
    )

    val restore = IconSpec(
        "restore",
        listOf(
            "M4.7 9A8 8 0 1 1 6.3 17.6",
            "M3.5 4.5V9.5H8.5"
        ),
        listOf(rr(10.0, 10.0, 14.0, 14.0, 1.0))
    )

    // ---- about ----------------------------------------------------------------------------------

    val star = IconSpec(
        "star",
        listOf(
            "M12 3.5L14.29 9.34L20.56 9.72L15.71 13.71L17.29 19.78L12 16.4L6.71 19.78L8.29 13.71L3.44 9.72L9.71 9.34Z"
        )
    )

    val verified = IconSpec(
        "verified",
        listOf(
            "M20.9 12L18.3 14.61L18.29 18.29L14.61 18.3L12 20.9L9.39 18.3L5.71 18.29L5.7 14.61" +
                "L3.1 12L5.7 9.39L5.71 5.71L9.39 5.7L12 3.1L14.61 5.7L18.29 5.71L18.3 9.39Z",
            "M8.7 12.2L11 14.5L15.3 9.8"
        )
    )

    val privacy = IconSpec(
        "privacy",
        listOf(
            "M12 3L19.5 6V11.5C19.5 16 16.5 19.5 12 21C7.5 19.5 4.5 16 4.5 11.5V6Z",
            "M12 11.5V15"
        ),
        listOf(circle(12.0, 10.2, 1.6))
    )

    val science = IconSpec(
        "science",
        listOf(
            "M9 3.5H15",
            "M10.5 3.5V9.5L4.9 18.2A1.5 1.5 0 0 0 6.2 20.5H17.8A1.5 1.5 0 0 0 19.1 18.2L13.5 9.5V3.5",
            "M7.5 15H16.5"
        )
    )

    val wand = IconSpec(
        "wand",
        listOf(
            "M4 20L13.5 10.5",
            "M17.5 3C17.5 5.2 18.8 6.5 21 6.5C18.8 6.5 17.5 7.8 17.5 10C17.5 7.8 16.2 6.5 14 6.5C16.2 6.5 17.5 5.2 17.5 3Z",
            "M7 4V6.5",
            "M5.75 5.25H8.25",
            "M19 13V15.5",
            "M17.75 14.25H20.25"
        )
    )

    val template = IconSpec(
        "template",
        listOf("M3.5 3.5H11V11H20.5V20.5H3.5Z", rr(14.5, 3.5, 20.5, 7.5, 1.2))
    )

    /** Every icon of the set, in display order. */
    val ALL: List<IconSpec> = listOf(
        back, forward, undo, add, addElement, edit, more, delete, check, checkCircle, close,
        copy, save, share, openExternal, download, settings,
        info, help, warning,
        home, room, apartment,
        arScan, view3d, view2d,
        ruler, height, diagonal,
        door, window, radiator, niche, otherElement, pillar,
        socket, switch, water, drain, gas,
        rotate90, snap, palette, focusCenter,
        camera, gallery, note, flashOn, flashOff,
        lockOpen, link,
        calculate, restore,
        star, verified, privacy, science, wand, template
    )
}
