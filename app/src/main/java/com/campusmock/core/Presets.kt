package com.campusmock.core

/**
 * Preset venues built from OpenStreetMap boundary polygons retrieved on 2026-11-21.
 *
 * Data: © OpenStreetMap contributors, ODbL 1.0. Polygons are the mapped sports-centre
 * boundaries, not surveyed running lanes. Reference routes are ellipses fitted inside those
 * boundaries (>= 2.7 m clearance) — every site is therefore marked "not field-calibrated" and the
 * user should verify/adjust on site.
 *
 * OSM ways:
 *  - 武汉大学桂园操场             way/737191905, alt name 桂操
 *  - 武汉大学信息学部竹园田径场   way/1382683958, alt name 竹园操场
 *  - 武汉大学医学部杏林田径场     way/1382721845, alt name 杏林田径场
 */
object Presets {
    private const val SOURCE_GUIYUAN = "OpenStreetMap way/737191905 · ODbL · 2026-11-21"
    private const val SOURCE_ZHUYUAN = "OpenStreetMap way/1382683958 · ODbL · 2026-11-21"
    private const val SOURCE_XINGLIN = "OpenStreetMap way/1382721845 · ODbL · 2026-11-21"

    val sites: List<Site>
        get() = listOf(guiyuan(), zhuyuan(), xinglin())

    fun byId(id: String): Site? = sites.firstOrNull { it.id == id }

    private fun withRoute(site: Site, oval: Oval): Site =
        site.copy(route = Geo.ellipsePoints(oval, steps = 180))

    private fun guiyuan(): Site {
        val fence = listOf(
            LatLng(30.5391589, 114.3546286), LatLng(30.5391605, 114.3546568),
            LatLng(30.5391291, 114.3546888), LatLng(30.5391204, 114.3547322),
            LatLng(30.5391183, 114.3547717), LatLng(30.5391282, 114.3547997),
            LatLng(30.5391988, 114.3548902), LatLng(30.5392419, 114.3549472),
            LatLng(30.5392876, 114.3550165), LatLng(30.5393421, 114.3551155),
            LatLng(30.5394011, 114.3552422), LatLng(30.5394417, 114.3553434),
            LatLng(30.5395070, 114.3555068), LatLng(30.5395654, 114.3556702),
            LatLng(30.5396288, 114.3558775), LatLng(30.5402943, 114.3557692),
            LatLng(30.5403459, 114.3557608), LatLng(30.5403444, 114.3557468),
            LatLng(30.5403431, 114.3557356), LatLng(30.5403774, 114.3557299),
            LatLng(30.5406474, 114.3556851), LatLng(30.5406964, 114.3556769),
            LatLng(30.5406980, 114.3556901), LatLng(30.5407003, 114.3557031),
            LatLng(30.5407488, 114.3556953), LatLng(30.5409469, 114.3556633),
            LatLng(30.5409490, 114.3555484), LatLng(30.5411046, 114.3555504),
            LatLng(30.5411254, 114.3555390), LatLng(30.5411462, 114.3555214),
            LatLng(30.5411678, 114.3554995), LatLng(30.5411787, 114.3554760),
            LatLng(30.5411937, 114.3554035), LatLng(30.5412028, 114.3553150),
            LatLng(30.5412057, 114.3552448), LatLng(30.5412060, 114.3551776),
            LatLng(30.5411993, 114.3551116), LatLng(30.5411880, 114.3550046),
            LatLng(30.5411575, 114.3547947), LatLng(30.5410880, 114.3542772),
            LatLng(30.5401181, 114.3544562)
        )
        val oval = Oval(LatLng(30.5402587, 114.3550570), 98.4, 49.2, 0.0)
        return withRoute(
            Site(
                id = "osm-way-737191905",
                name = "武汉大学桂园操场",
                source = SOURCE_GUIYUAN,
                calibrated = false,
                fence = fence,
                route = emptyList(),
                oval = oval
            ),
            oval
        )
    }

    private fun zhuyuan(): Site {
        val fence = listOf(
            LatLng(30.5308291, 114.3551700), LatLng(30.5308266, 114.3561070),
            LatLng(30.5308262, 114.3562726), LatLng(30.5302264, 114.3562705),
            LatLng(30.5301997, 114.3562704), LatLng(30.5301997, 114.3562458),
            LatLng(30.5301997, 114.3562277), LatLng(30.5301998, 114.3562048),
            LatLng(30.5298434, 114.3562043), LatLng(30.5298433, 114.3562441),
            LatLng(30.5298433, 114.3562693), LatLng(30.5298157, 114.3562692),
            LatLng(30.5291903, 114.3562668), LatLng(30.5291934, 114.3551640),
            LatLng(30.5300630, 114.3551672)
        )
        val oval = Oval(LatLng(30.5300117, 114.3557195), 88.1, 40.0, 0.0)
        return withRoute(
            Site(
                id = "osm-way-1382683958",
                name = "武汉大学信息学部竹园田径场",
                source = SOURCE_ZHUYUAN,
                calibrated = false,
                fence = fence,
                route = emptyList(),
                oval = oval
            ),
            oval
        )
    }

    private fun xinglin(): Site {
        val fence = listOf(
            LatLng(30.5581100, 114.3466814), LatLng(30.5581494, 114.3478677),
            LatLng(30.5581608, 114.3482798), LatLng(30.5580996, 114.3482822),
            LatLng(30.5579704, 114.3483985), LatLng(30.5579726, 114.3484755),
            LatLng(30.5579743, 114.3485168), LatLng(30.5573521, 114.3485565),
            LatLng(30.5572772, 114.3484651), LatLng(30.5572129, 114.3466496),
            LatLng(30.5580624, 114.3465297)
        )
        val oval = Oval(LatLng(30.5576876, 114.3475449), 89.3, 44.7, 90.0)
        return withRoute(
            Site(
                id = "osm-way-1382721845",
                name = "武汉大学医学部杏林田径场",
                source = SOURCE_XINGLIN,
                calibrated = false,
                fence = fence,
                route = emptyList(),
                oval = oval
            ),
            oval
        )
    }
}
