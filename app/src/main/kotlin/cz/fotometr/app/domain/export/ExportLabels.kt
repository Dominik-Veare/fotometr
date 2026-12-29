package cz.fotometr.app.domain.export

import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.WallElementType

/**
 * Every piece of human-readable text [PdfFloorPlanExporter] prints. The exporter stays free of
 * Android resources: the app builds an instance from string resources (see
 * `ExportShareHelper.pdfLabels`), tests and fallbacks use the English defaults.
 *
 * Labels of the form "Date", "Area" are printed as `"<label>: <value>"`.
 */
data class PdfLabels(
    // Title blocks
    val defaultTitle: String = "Floor plan",
    val overviewSubtitle: String = "Floor plan overview",
    val roomDetailSubtitle: String = "Room detail",
    /** Stands in for a blank project name in the room page subtitle. */
    val defaultApartmentName: String = "Flat",
    val defaultRoomName: (number: Int) -> String = { "Room $it" },
    val date: String = "Date",
    val client: String = "Client",
    val address: String = "Address",
    /** Printed as `"<scale> 1 : 50"`. */
    val scale: String = "Scale",
    val totalArea: String = "Total area",
    val roomCount: String = "Rooms",
    val ceilingHeight: String = "Ceiling height",
    val area: String = "Area",
    val perimeter: String = "Perimeter",
    val wallArea: String = "Wall area",
    val noRooms: String = "No measured rooms",

    // Drawing
    /** Printed in the room label as `"h = 2,60 m"`. */
    val ceilingHeightSymbol: String = "h",
    /** Prefix of wall numbers: `"W1"`, `"W2"`… */
    val wallPrefix: String = "W",

    // Room summary table on the overview page
    val summaryTitle: String = "Room overview",
    val columnRoom: String = "Room",
    val columnArea: String = "Area",
    val columnHeight: String = "Height",
    val columnPerimeter: String = "Perimeter",
    val moreRooms: (count: Int) -> String = { "… and $it more (see the room detail pages)" },
    val totalFloorArea: String = "Total floor area",
    val totalPerimeter: String = "Room perimeter",
    val totalWallArea: String = "Wall area excl. windows and doors",

    // Legend
    val legendTitle: String = "Legend",
    val legendPillar: String = "Pillar",

    // Element tables on the room pages
    val wallElementsTitle: String = "Wall elements",
    val columnWall: String = "Wall",
    val columnElement: String = "Element",
    val columnSize: String = "W × H",
    val columnOffset: String = "Offset",
    val columnSill: String = "Sill",
    val noWallElements: String = "No wall elements",
    val moreElements: (count: Int) -> String = {
        if (it == 1) "… and 1 more element (did not fit on the page)"
        else "… and $it more elements (did not fit on the page)"
    },
    /** Printed instead of listing outlets that are dimensioned in the wall views. */
    val outletsInWallViews: String = "Sockets and outlets: see wall views",
    val wallViewsSubtitle: String = "Wall views",
    val wallViewsNote: String = "Seen from inside the room, outlets measured to their centre",
    val photosSubtitle: String = "Photos",
    val pillarsTitle: String = "Free-standing elements (pillars)",
    val columnName: String = "Name",
    val columnShape: String = "Shape",
    val columnDimensions: String = "Dimensions",
    val morePillars: (count: Int) -> String = { "… and $it more (did not fit on the page)" },
    val noteTitle: String = "Note",

    // Enum names
    val elementTypeName: (WallElementType) -> String = { type ->
        when (type) {
            WallElementType.DOOR -> "Door"
            WallElementType.WINDOW -> "Window"
            WallElementType.RADIATOR -> "Radiator"
            WallElementType.NICHE -> "Niche"
            WallElementType.CUSTOM -> "Other element"
            WallElementType.SOCKET -> "Socket"
            WallElementType.SWITCH -> "Switch"
            WallElementType.WATER -> "Water"
            WallElementType.DRAIN -> "Drain"
            WallElementType.GAS -> "Gas"
        }
    },
    val pillarShapeName: (PillarShape) -> String = { shape ->
        when (shape) {
            PillarShape.RECTANGULAR -> "Rectangular"
            PillarShape.CIRCULAR -> "Round"
        }
    }
) {
    companion object {
        /** English labels: used by tests and whenever no localised instance is passed. */
        val Default = PdfLabels()
    }
}

/**
 * Human-readable text [DxfExporter] writes besides user data. Everything passes through
 * `DxfExporter.sanitizeDxfText`, so labels with diacritics still give a 7-bit ASCII file.
 */
data class DxfLabels(
    /** Printed in the room label as `"h = 2,60 m"`. */
    val ceilingHeightSymbol: String = "h"
) {
    companion object {
        /** English labels: used by tests and whenever no localised instance is passed. */
        val Default = DxfLabels()
    }
}
