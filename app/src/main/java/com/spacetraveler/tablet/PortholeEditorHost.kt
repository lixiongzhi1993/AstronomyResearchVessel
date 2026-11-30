package com.spacetraveler.tablet

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.autopilot.ApproachSteering
import com.spacetraveler.autopilot.DepartureCourse
import com.spacetraveler.autopilot.PathClearance
import com.spacetraveler.autopilot.DockedInputGate
import com.spacetraveler.autopilot.DockedShipOperations
import com.spacetraveler.autopilot.LandingAttempt
import com.spacetraveler.autopilot.LandingRejectReason
import com.spacetraveler.autopilot.LandingTargetGuard
import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteDirector
import com.spacetraveler.autopilot.RouteDraft
import com.spacetraveler.autopilot.RouteEvent
import com.spacetraveler.autopilot.RouteEventKind
import com.spacetraveler.autopilot.RoutePlan
import com.spacetraveler.autopilot.RouteRunner
import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.autopilot.RouteTarget
import com.spacetraveler.autopilot.RouteWaypointCheck
import com.spacetraveler.autopilot.routeRunInfoOf
import com.spacetraveler.autopilot.GroundTrackAlign
import com.spacetraveler.autopilot.LateralSweepLaw
import com.spacetraveler.autopilot.ShipOperations
import com.spacetraveler.autopilot.ShipTelemetry
import com.spacetraveler.autopilot.ShipWaypoint
import com.spacetraveler.autopilot.SurfaceApproach
import com.spacetraveler.autopilot.WaypointAim
import com.spacetraveler.autopilot.WaypointClearance
import com.spacetraveler.autopilot.SkyBodyDatum
import com.spacetraveler.autopilot.AimDirection
import com.spacetraveler.autopilot.DetourGates
import com.spacetraveler.autopilot.DetourCourse
import com.spacetraveler.autopilot.SurfaceCommand
import com.spacetraveler.autopilot.SurfaceGeometry
import com.spacetraveler.autopilot.SurfacePhase
import com.spacetraveler.autopilot.SurfaceTelemetry
import com.spacetraveler.autopilot.DescentProfileProbe
import com.spacetraveler.autopilot.DescentProfileReading
import com.spacetraveler.autopilot.DescentProfileVerdict
import com.spacetraveler.landing.LandingDiskGeometry
import com.spacetraveler.landing.LandingFootprint
import com.spacetraveler.landing.LandingReadout
import com.spacetraveler.landing.LandingSite
import com.spacetraveler.landing.adapter.LandingHologram
import com.spacetraveler.surface.SurfaceBandSpec
import com.spacetraveler.surface.SurfaceContact
import com.spacetraveler.surface.SurfaceContactMode
import com.spacetraveler.surface.SurfaceHandoverLatch
import com.spacetraveler.surface.LandingHold
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.LandingBodyClass
import com.spacetraveler.planet.LandingPermission
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.atmosphere.GasGiantDescent
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.surface.PlanetAppearanceSource
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.planet.LandingVisualProfile
import com.spacetraveler.surface.SurfaceDrawDistance
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainPath
import com.spacetraveler.surface.TerrainStreamer
import com.spacetraveler.surface.tiled.TileBudget
import com.spacetraveler.surface.TerrainRelief
import com.spacetraveler.surface.ProceduralTerrainRelief
import com.spacetraveler.surface.FlatTerrainRelief
import com.spacetraveler.surface.terrainReliefNeedsRealData
import com.spacetraveler.surface.landformReliefOf
import com.spacetraveler.surface.LandformTerrainRelief
import com.spacetraveler.surface.terrainReliefOf
import com.spacetraveler.surface.TerrainTakeoverGate
import com.spacetraveler.surface.TerrainTakeoverLatch
import com.spacetraveler.surface.adapter.BakedHorizonShadowSource
import com.spacetraveler.surface.adapter.DisabledHorizonShadowSource
import com.spacetraveler.surface.adapter.EarthSkinLoader
import com.spacetraveler.surface.adapter.EarthDemTexture
import com.spacetraveler.surface.adapter.EarthAlbedoTexture
import com.spacetraveler.surface.adapter.HorizonShadowControls
import com.spacetraveler.surface.adapter.HorizonShadowSource
import com.spacetraveler.surface.adapter.TerrainSurfaceRig
import com.spacetraveler.surface.AtmosphereSky
import com.spacetraveler.surface.CloudDeck
import com.spacetraveler.surface.CloudLayer
import com.spacetraveler.surface.SunDisk
import com.spacetraveler.surface.GroundSkyOrientation
import com.spacetraveler.surface.groundSkyLook
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SystemBodyTable
import com.spacetraveler.universe.VirtualDesignation
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.flight.CockpitShake
import com.spacetraveler.flight.ArrivalRecord
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.flight.FlightInput
import com.spacetraveler.flight.FlightOperation
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.flight.FlightSession
import com.spacetraveler.horizon.WorldHorizon
import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.isStationary
import com.spacetraveler.flight.ShakeModel
import com.spacetraveler.flight.SystemCruiseBand
import com.spacetraveler.egress.EgressAvailability
import com.spacetraveler.egress.EgressConditions
import com.spacetraveler.egress.EgressHandoverLatch
import com.spacetraveler.egress.EgressPhase
import com.spacetraveler.egress.EgressPlacement
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.egress.PortalPlacement
import com.spacetraveler.egress.PortalSpot
import com.spacetraveler.egress.SurfaceHandover
import com.spacetraveler.surface.TerrainStandability
import com.spacetraveler.egress.adapter.EgressPortalRig
import com.spacetraveler.egress.egressAvailabilityOf
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.TierTransition
import com.spacetraveler.flight.TierControlMode
import com.spacetraveler.flight.VoidExitRecord
import com.spacetraveler.flight.WaypointRecord
import com.spacetraveler.flight.PassedByRecord
import com.spacetraveler.math.describe
import com.spacetraveler.flight.isStartStopCrossing
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.navigation.SurfaceAttitude
import com.spacetraveler.navigation.SurfaceAttitudeReadout
import com.spacetraveler.navigation.SurfaceEnu
import com.spacetraveler.navigation.SurfaceGeo
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.warp.LegLoadStage
import com.spacetraveler.warp.PaceTraceGate
import com.spacetraveler.navigation.FlightTelemetry
import com.spacetraveler.navigation.ApproachCorridor
import com.spacetraveler.navigation.LocationChain
import com.spacetraveler.navigation.adapter.SkyFlightRig
import com.spacetraveler.navigation.adapter.initialModelAttitude
import com.spacetraveler.navigation.adapter.initialShipAttitude
import com.spacetraveler.navigation.adapter.shakeRotation
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.navigation.SkyProfile
import com.spacetraveler.navigation.StarDustRig
import com.spacetraveler.navigation.StarDustWindowFrame
import com.spacetraveler.navigation.buildFlightTelemetry
import com.spacetraveler.readout.formatWarpDistance
import com.spacetraveler.readout.ReadoutLanguage
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.statusText
import com.spacetraveler.navigation.locationChainOf
import com.spacetraveler.navigation.skyProfileOf
import com.spacetraveler.navigation.StarDustLengthTable
import com.spacetraveler.platform.CabinLayoutStore
import com.spacetraveler.platform.DefaultContainerName
import com.spacetraveler.platform.EmulatorRuntime
import com.spacetraveler.platform.perfTrace
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.room.FLOOR_LEVEL_BAND_M
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.RoomScanOutcome
import com.spacetraveler.room.RoomScanPhase
import com.spacetraveler.room.RoomScanStatus
import com.spacetraveler.room.WallFacing
import com.spacetraveler.room.admittedHorizontal
import com.spacetraveler.room.demoRoomScan
import com.spacetraveler.room.describe
import com.spacetraveler.room.floorReferenceYOf
import com.spacetraveler.room.hostWalls
import com.spacetraveler.room.isDemoRoom
import com.spacetraveler.room.rejection
import com.spacetraveler.room.wallFacingOf
import com.spacetraveler.navsphere.AnchorRay
import com.spacetraveler.navsphere.NavAnchorDrag
import com.spacetraveler.navsphere.NavSphereGeometry
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.anchorGripAllowed
import com.spacetraveler.navsphere.ShipAnchorPose
import com.spacetraveler.navsphere.NavSphereRenderState
import com.spacetraveler.navsphere.NavTargetBadge
import com.spacetraveler.navsphere.NavTargetMarker
import com.spacetraveler.navsphere.NavWarpHint
import com.spacetraveler.navsphere.WarpHintKind
import com.spacetraveler.navsphere.navWarpHintOf
import com.spacetraveler.navsphere.navTargetBadges
import com.spacetraveler.navsphere.navTargetDotLevel
import com.spacetraveler.navsphere.navTargetReadoutOf
import com.spacetraveler.navsphere.navSphereLinesVisible
import com.spacetraveler.navsphere.navLinesModeText
import com.spacetraveler.navsphere.navSphereProbeLine
import com.spacetraveler.navsphere.navSphereProbeSamples
import com.spacetraveler.navsphere.NAV_PROBE_DRIFT_THRESHOLD_DEGREES
import com.spacetraveler.navsphere.adapter.NavTargetReadoutQuad
import com.spacetraveler.navsphere.adapter.NavWarpHintQuad
import com.spacetraveler.navsphere.adapter.NavSpherePortalLayer
import com.spacetraveler.navsphere.adapter.NavSphereRig
import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.settings.AppLanguageSettings
import com.spacetraveler.settings.FoveationSettings
import com.spacetraveler.settings.GraphicsPreset
import com.spacetraveler.settings.NavSphereSettings
import com.spacetraveler.settings.SkyQualitySettings
import com.spacetraveler.settings.TabletTextScale
import com.spacetraveler.settings.TabletTextScaleSettings
import com.spacetraveler.settings.UniverseDataSettings
import com.spacetraveler.settings.WorldHorizonRingSettings
import com.spacetraveler.hud.HUD_PORTAL_GLOW_COUNT
import com.spacetraveler.hud.HUD_PORTAL_MIN_VISIBLE_REVEAL
import com.spacetraveler.hud.HudDeckAutoCollapse
import com.spacetraveler.hud.HudDeckClick
import com.spacetraveler.hud.HudDeckHit
import com.spacetraveler.hud.HudDeckHubGrab
import com.spacetraveler.hud.HudDeckPortal
import com.spacetraveler.hud.HudDeckRasterizer
import com.spacetraveler.hud.HudDeckSide
import com.spacetraveler.hud.HudDeckSpec
import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudHoldDwell
import com.spacetraveler.hud.HudLockDwell
import com.spacetraveler.hud.HudPanelContent
import com.spacetraveler.hud.HudPanelExtras
import com.spacetraveler.hud.HudPanelPoint
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelRasterizer
import com.spacetraveler.hud.adapter.unitHudQuadMesh
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudPanelSpec
import com.spacetraveler.navigation.HudPlanetRow
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.HudPointerSource
import com.spacetraveler.hud.HudPortalPhase
import com.spacetraveler.hud.HudSnapshot
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.edgeLineHeightMeters
import com.spacetraveler.hud.edgeLineWidthMeters
import com.spacetraveler.hud.followHudPanelPose
import com.spacetraveler.hud.hudCollapsedIconHit
import com.spacetraveler.hud.hudCursorPlacement
import com.spacetraveler.hud.hudDeckClickAction
import com.spacetraveler.hud.hudDeckContents
import com.spacetraveler.hud.hudDeckEdgeLinePose
import com.spacetraveler.hud.hudDeckHubPose
import com.spacetraveler.hud.hudDeckLineLabelAt
import com.spacetraveler.hud.hudDeckLockTargetAt
import com.spacetraveler.hud.hudDeckPick
import com.spacetraveler.hud.hudDeckPickVisible
import com.spacetraveler.hud.hudDeckSlotPose
import com.spacetraveler.hud.hudEdgeLineRgb
import com.spacetraveler.hud.hudHubPlacementDegrees
import com.spacetraveler.hud.hudPanelCrop
import com.spacetraveler.hud.hudPanelPointM
import com.spacetraveler.hud.hudPointerAzimuthDegrees
import com.spacetraveler.hud.hudPointerElevationDegrees
import com.spacetraveler.hud.hudPortalGlowRgb
import com.spacetraveler.hud.hudRouteReadoutOf
import com.spacetraveler.hud.HudPortalGlowSquare
import com.spacetraveler.hud.wrapDegrees
import com.spacetraveler.hud.adapter.ControllerHandPose
import com.spacetraveler.hud.adapter.ControllerRaySource
import com.spacetraveler.hud.adapter.HudDeckCropMesh
import com.spacetraveler.hud.adapter.HudPanelEntity
import com.spacetraveler.hud.adapter.HudSolidQuadEntity
import com.spacetraveler.navigation.hudPlanetRows
import com.spacetraveler.readout.orbitDistanceOf
import com.spacetraveler.readout.orbitRadiusTextOf
import com.spacetraveler.readout.targetDistanceTextOf
import com.spacetraveler.navigation.adapter.skyRotation
import com.spacetraveler.navigation.ArrivalApproach
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemDeparture
import com.spacetraveler.navigation.SystemSkyFromCruise
import com.spacetraveler.navigation.OrbitRingRefreshGate
import com.spacetraveler.navigation.SolarSystemOpening
import com.spacetraveler.navigation.SystemOrbitRings
import com.spacetraveler.navigation.SystemBodyOrbitProbe
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.SystemCenterProbe
import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.BlackHoleTestSystem
import com.spacetraveler.universe.AsteroidBelts
import com.spacetraveler.universe.StructureDockScale
import com.spacetraveler.universe.ArrivalBodyPreload
import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyTargetFinder
import com.spacetraveler.universe.discAtlasStatsLine
import com.spacetraveler.universe.lastDiscAtlasStats
import com.spacetraveler.universe.GalaxySkyTextureCache
import com.spacetraveler.universe.GalaxySkyBakeOrder
import com.spacetraveler.universe.GalaxyModelRecipe
import com.spacetraveler.universe.SkyFollow
import com.spacetraveler.galaxy.GalacticFrame
import com.spacetraveler.galaxy.GalacticObserver
import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.universe.InteriorSkyRadianceSource
import com.spacetraveler.universe.sharedDeepSkyAtlasTexture
import com.spacetraveler.universe.adapter.galaxyModelProbeLine
import com.spacetraveler.universe.adapter.galaxyModelProbeShiftLine
import com.spacetraveler.universe.adapter.galaxyDiskDiagnosticsLine
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.surface.SurfaceSkyDistance
import com.spacetraveler.debug.probe.surface.SurfaceSunPhase
import com.spacetraveler.surface.MillimeterTier
import com.spacetraveler.surface.gpu.PlanetSurfaceShaderRequest
import com.spacetraveler.debug.probe.surface.PlanetSurfaceGpuProbe
import com.spacetraveler.debug.probe.surface.DepthPrecisionChart
import com.spacetraveler.debug.probe.surface.DepthPrecisionModel
import com.spacetraveler.debug.probe.surface.TerrainStreamProbe
import com.spacetraveler.debug.probe.scene.SceneObjectInventory
import com.spacetraveler.debug.probe.scene.SceneObjectProbe
import com.spacetraveler.debug.probe.scene.SceneObjectSnapshot
import com.spacetraveler.debug.command.SCENE_LOG_DEFAULT_INTERVAL_SECONDS
import com.spacetraveler.debug.command.SCENE_LOG_MAX_INTERVAL_SECONDS
import com.spacetraveler.debug.command.SCENE_LOG_MIN_INTERVAL_SECONDS
import com.spacetraveler.universe.celestialBodySeedOf
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.ProceduralSkyFallback
import com.spacetraveler.universe.CelestialDepthCompression
import com.spacetraveler.star.StarExposure
import com.spacetraveler.starmap.AuthoredSystemPositions
import com.spacetraveler.starmap.ChartUniverse
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.starmap.StarMapNavSectionState
import com.spacetraveler.starmap.StarMapGesture
import com.spacetraveler.starmap.StarMapGestureInput
import com.spacetraveler.starmap.StarMapHand
import com.spacetraveler.starmap.StarMapNavStore
import com.spacetraveler.starmap.StarMapSearch
import com.spacetraveler.starmap.StarMapTargetList
import com.spacetraveler.starmap.StarMapTargets
import com.spacetraveler.starmap.StarMapFlightFeed
import com.spacetraveler.starmap.starMapListRows
import com.spacetraveler.starmap.starMapSearchRows
import com.spacetraveler.starmap.adapter.StarMapSandboxHost
import com.spacetraveler.starmap.adapter.registerStarMapPanel
import com.spacetraveler.tablet.flightdemo.AUTOPILOT_TIMELINE
import com.spacetraveler.tablet.flightdemo.TIER_DRILL_STEPS
import com.spacetraveler.tablet.surface.SurfaceBandAssembly
import com.spacetraveler.tablet.flightdemo.TIER_DRILL_STEP_SECONDS
import com.spacetraveler.tablet.flightdemo.TIER_DRILL_TIME_SCALE
import com.spacetraveler.tablet.flightdemo.TIER_DRILL_TIMELINE
import com.spacetraveler.tablet.flightdemo.WARP_DRILL_TIMELINE
import com.spacetraveler.tablet.ui.readoutTextsOf
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderCandidate
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTargetClassifier
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTierFrameInput
import com.spacetraveler.universe.RenderTierPump
import com.spacetraveler.universe.ArrivalBodyAngles
import com.spacetraveler.universe.ArrivalPinPlanner
import com.spacetraveler.universe.renderBodyKindOf
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SkyBackdropPhase
import com.spacetraveler.universe.SkyBackdropTransition
import com.spacetraveler.lighting.SystemLightModel
import com.spacetraveler.lighting.adapter.SystemLightRig
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SunAngularSize
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.VoidGalaxy
import com.spacetraveler.universe.VoidSkyLayout
import com.spacetraveler.universe.WAIT_ASSETS_TIMEOUT_SECONDS
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.sharedVoidSkyTexture
import com.spacetraveler.universe.systemBodyTargetsOf
import com.spacetraveler.warp.WarpEvent
import com.spacetraveler.warp.WarpExitBeacon
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpAddress
import com.spacetraveler.starmap.HomeReturnTargets
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.universe.BodyAddress
import com.spacetraveler.universe.PlanetarySystemSources
import com.spacetraveler.flight.FlightSave
import com.spacetraveler.platform.FlightSaveStore
import com.spacetraveler.platform.PortholeStore
import com.spacetraveler.platform.RoutePlanStore
import com.spacetraveler.warp.WarpModelPlacement
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.universe.adapter.GalaxyDistanceChart
import com.spacetraveler.universe.adapter.CHART_PANELS
import com.spacetraveler.universe.adapter.MAX_CHART_PANELS
import com.spacetraveler.universe.adapter.MINIMUM_ANGULAR_SCALE
import com.spacetraveler.universe.adapter.chartPanelsFor
import com.spacetraveler.universe.adapter.WarpApproachRig
import com.spacetraveler.universe.adapter.GalaxyDepartureRig
import com.spacetraveler.universe.adapter.GalaxyDiskShader
import com.spacetraveler.warp.GalaxyDepartureTimeline
import com.spacetraveler.warp.WarpApproachStage
import com.spacetraveler.warp.WarpApproachTimeline
import com.spacetraveler.warp.WarpApproachVisual
import com.spacetraveler.warp.WarpSkyHandoff
import com.spacetraveler.warp.WarpLens
import com.spacetraveler.warp.WarpRedshiftCurtain
import com.spacetraveler.warp.WarpShearVision
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit
import com.spacetraveler.universe.GalacticSkyLayout
import com.spacetraveler.universe.ClusterDockLayout
import com.spacetraveler.universe.DockingSweep
import com.spacetraveler.warp.StructureApproachGate
import com.spacetraveler.universe.PORTHOLE_SKY_RADIUS_M
import com.spacetraveler.porthole.PortholeSpace
import com.spacetraveler.porthole.SkyRingAxis
import com.spacetraveler.porthole.SkyRingAxisFrame
import com.spacetraveler.universe.UniverseWorldDecorator
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.WINDOW_HEIGHT_M
import com.spacetraveler.universe.WINDOW_SILL_HEIGHT_M
import com.spacetraveler.universe.WINDOW_WIDTH_M
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.galaxyTileOf
import com.spacetraveler.universe.playerEyePositionM
import com.spacetraveler.debug.DEBUG_FLIGHT_AUTOPILOT
import com.spacetraveler.debug.DEBUG_EARTH_REAL_SKIN
import com.spacetraveler.debug.DEBUG_LAND_LATITUDE_DEG
import com.spacetraveler.debug.DEBUG_LAND_LONGITUDE_DEG
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.debug.DEBUG_TERRAIN_LANDFORMS
import com.spacetraveler.debug.DEBUG_TERRAIN_RELIEF
import com.spacetraveler.debug.DEBUG_TERRAIN_RELIEF_BODIES
import com.spacetraveler.debug.DEBUG_APPROACH_DEMO
import com.spacetraveler.debug.DEBUG_SKY_BACKDROP_DEMO
import com.spacetraveler.debug.DEBUG_VOID_SKY_DEMO
import com.spacetraveler.debug.DEBUG_PROCEDURAL_SKY_DEMO
import com.spacetraveler.debug.DEBUG_MULTI_PORTHOLE_LAYOUT
import com.spacetraveler.debug.DEBUG_OBSERVATION_PORTHOLES
import com.spacetraveler.debug.DEBUG_PORTHOLE_EDIT_DEMO
import com.spacetraveler.debug.DEBUG_FLIGHT_INPUT_LOG
import com.spacetraveler.debug.DEBUG_STAR_DUST_LOG
import com.spacetraveler.debug.DEBUG_TIER_DRILL
import com.spacetraveler.debug.DEBUG_SKY_RADIUS_M
import com.spacetraveler.debug.DEBUG_COMPACT_SYSTEM_ID_PREFIX
import com.spacetraveler.debug.DEBUG_PLANET_VIEW_HALF_ANGLE_DEG
import com.spacetraveler.debug.DEBUG_START_IN_FRONT_OF_COMPACT
import com.spacetraveler.debug.DEBUG_START_IN_FRONT_OF_STAR
import com.spacetraveler.debug.DEBUG_START_NEAR_PLANET
import com.spacetraveler.debug.DEBUG_START_NEAR_STAR
import com.spacetraveler.debug.DEBUG_STAR_SYSTEM_ID_PREFIX
import com.spacetraveler.debug.DEBUG_STAR_VIEW_DISTANCE_AU
import com.spacetraveler.debug.DEBUG_WARP_AIM_TARGET
import com.spacetraveler.debug.DEBUG_WARP_DRILL
import com.spacetraveler.debug.DEBUG_TABLET_START_IN_FLIGHT
import com.spacetraveler.debug.DEBUG_TABLET_UI_TOUR
import com.spacetraveler.debug.DEBUG_HMD_TRACKING_LOG
import com.spacetraveler.debug.command.DebugCommand
import com.spacetraveler.debug.command.DebugCommandInbox
import com.spacetraveler.debug.command.DebugCommandServer
import com.spacetraveler.debug.command.FaceTarget
import com.spacetraveler.debug.command.TabletAppTarget
import com.spacetraveler.debug.command.TraceLogAction
import com.spacetraveler.debug.command.describe
import com.spacetraveler.debug.perf.ProcessResourceMonitor
import com.spacetraveler.trace.FlightTrace
import com.spacetraveler.trace.FlowStage
import com.spacetraveler.trace.FlowWatchdog
import com.spacetraveler.trace.TraceChannel
import com.spacetraveler.trace.TraceCounters
import com.spacetraveler.window.activity.GazeDirectionSmoother
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.activity.WorldContentTierGate
import com.spacetraveler.window.demo.installFlightViewport
import com.spacetraveler.window.demo.installMarkedWallViewport
import com.spacetraveler.window.demo.installMultiPortholeLayout
import com.spacetraveler.window.demo.installObservationPortholes
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PortholeScene
import com.spacetraveler.window.render.RealPortholeUniverse
import com.spacetraveler.window.render.RoomSurfaceSet
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.render.buildRoomSurfaces
import com.spacetraveler.window.render.viewedFromRoomSide
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.session.PortholeRegistryCodec
import com.spacetraveler.window.session.PortholeSnapshot
import com.spacetraveler.window.session.PortholeWallOption
import com.spacetraveler.window.session.WindowAttachResult
import com.spacetraveler.window.session.WindowMoveResult
import com.spacetraveler.window.session.clampIntoWall
import com.spacetraveler.window.model.MAX_SHAPES_PER_WINDOW
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.editing.PortholeEditorState
import java.io.File
import java.io.FileOutputStream
import java.util.EnumMap
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import com.spacetraveler.window.pages.PortholePage
import com.spacetraveler.window.pages.ScanGateAction
import com.spacetraveler.window.pages.scanGateCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.spacetraveler.drive.TierShiftReason
import com.spacetraveler.drive.TierController

/**
 * 开局能从存档还原的那一份场景（P1-A7）。
 *
 * 只有在**行星系层**才谈得上"还原窗外"：星系 / 团层没有系内船位的语义，
 * 存下来的 `systemPositionAu` 无从解释。所以解析失败（缺行星系 / 生成器取不到系统）
 * 时整份作废、回到默认开局，而不是"半还原"（层级写了新星系、窗外还是太阳系）。
 *
 * @param save 原样保存的存档（层级 / 全局位置 / 锁定都要用）
 * @param system 按 [FlightSave.address] 里 `systemId` 生成的同一套行星系
 * @param ship 系内船位（AU，系内局部坐标；由存档的 `systemPositionAu` 还原）
 * @param frameForward 系内局部 +Z 在天球上的方向（已归一化；坏数据退回 +Z）
 */
private data class RestoredFlightScene(
    val save: FlightSave,
    val system: PlanetarySystem,
    val ship: SystemCruiseState,
    val frameForward: Vec3,
)

/**
 * 舷窗编辑系统的**组合根**：把"房间扫描 / 场景容器 / 贴图"三路异步输入合成一套编辑状态。
 *
 * ## 为什么需要这一层
 *
 * 三样输入到得先后不定：
 *
 * | 输入 | 什么时候到 |
 * | --- | --- |
 * | 场景内容容器 `content` | `SpatialView` 的 `initial`，启动时一次 |
 * | 房间扫描 `RoomScan` | 协程里，环境系统按需加载，1–10 s |
 * | 星空贴图 | `content` lambda 里同步生成（约 2 MB，耗时百毫秒级） |
 *
 * 面板一出现就要能画（否则玩家看到空白板），但编辑器要等墙面才知道"窗建在哪"。
 * 所以面板先注册（显示"正在扫描"），输齐了再建状态。`sync()` 幂等，
 * 先到的先存下，后到的补上。
 *
 * ## 与旧舷窗的关系
 *
 * 旧矩形舷窗（`universe/Porthole.kt`）已于 2026-10-31 **删除**，
 * 现在场景里只有组合几何舷窗这一条路径。融合要求注册表里至少有一扇 `REAL` 舷窗，
 * 多舷窗测试布置会先写进几扇真实窗，所以「融合保存」可以直接验。
 */
class PortholeEditorHost(context: Context) {

    /**
     * 应用上下文：只在调试路径上用（把烘焙好的天图导出成 PNG，见 [dumpGalaxySkyBitmap]）。
     *
     * 存 `applicationContext` 而不是 Activity：宿主可能比 Activity 活得久，
     * 拿 Activity 引用会让整棵视图树泄漏。
     */
    private val appContext: Context = context.applicationContext

    /**
     * 全息星图的长生命周期协程作用域。
     *
     * 跟宿主走（不是 `GlobalScope`，也不是某个 Compose 作用域）：星表的解析与微波背景贴图的
     * 解码要比面板 / 场景活得久 —— 场景重建不该让 1.8 MB 的表重读一遍。
     * `dispose()` 里跟着 [starMapHost] 一起取消。
     */
    private val starMapScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * 全息星图的组合根（实体 + 状态 + 面板动作）。
     *
     * ## 为什么锁定的读写是回调而不是直接持有会话
     *
     * 锁定的**真值**在 `FlightSession`（由它驱动跃迁时间线与导航球），而 `flight` 会在
     * 场景重建时被整体替换。回调每次现取 `flight`，星图自己不需要知道会话什么时候换过。
     */
    val starMapHost: StarMapSandboxHost =
        StarMapSandboxHost(
            context = appContext,
            scope = starMapScope,
            applyExternalLock = { target ->
                val session = flight
                if (session == null) {
                    false
                } else if (target == null) {
                    session.clearWarpTarget()
                } else {
                    // 星图锁的是**任意一个光点**，抽样目标表里可能没有它那一群的成员：
                    // 锁定前按需补表，否则抵达时查不到成员 → 被当成"错过"清掉（BUG-0107）
                    registerChartGroupForLock(session, target)
                    session.lockTarget(target)
                }
            },
            // 星图每次点击现取：关闭「开启虚拟天体」后立刻只锁到群这一级
            virtualBodies = { universeDataSettings.virtualBodiesEnabled },
        )

    /**
     * 上一帧的手柄手势输入，`StarMapGesture` 求增量用的基准。
     *
     * 拖拽 / 扭转 / 捏合都是**位姿变化量**，没有上一帧就没有增量；松开握持时
     * 下一帧的 `resolve` 返回 null（不跳），基准在这里跟着重置。
     */
    private var previousStarMapGesture: StarMapGestureInput? = null

    init {
        // 星表 1.8 MB / 38 053 行，解析是秒级 CPU 活：必须**在房间扫描期间**就开始读，
        // 否则 `buildWarpTargeting` 只能退到旧的深空星表（两套宇宙结构并存）。
        starMapHost.prefetch()
        // 上次会话把星图桌放在哪就放回哪（需求 5a）；没有记录 / 记录不可信时回默认左侧 45°
        CabinLayoutStore.loadStarMap(appContext)?.let { stored ->
            starMapHost.setAnchorOverride(Vector3(stored.x, stored.y, stored.z))
            Log.i(TAG_EDITOR_HOST, "CABIN-LAYOUT: 星图桌沿用上次位置 ${stored.describe()}")
        }
    }

    /**
     * 系统设置（星空画质等）。
     *
     * 放在宿主上而不是 Compose 的 `remember`：设置页与组合根（换贴图）都要读它，
     * 而且面板被平台重建时设置不能丢。
     */
    val skyQuality = SkyQualitySettings(context)

    /**
     * 导航球设置（球半径 / 飞船标定物可见性）。
     *
     * 与 [skyQuality] 同样放在宿主上：平板设置页写它、组合根每帧读它，
     * 面板被平台重建时不能丢。
     */
    val navSphereSettings = NavSphereSettings(context)

    /**
     * 分级渲染设置（注视分区开关 + 注视区半角）。
     *
     * 与 [skyQuality] / [navSphereSettings] 同样放在宿主上：平板设置页与调试指令都写它，
     * 组合根每帧读它灌进 `PortholeScene.setGazePartition`（`settings/FoveationSettings.kt`）。
     */
    val foveationSettings = FoveationSettings(context)

    /**
     * 宇宙数据设置（「开启虚拟天体」开关）。
     *
     * 与 [skyQuality] / [navSphereSettings] / [foveationSettings] 同样放在宿主上：
     * 平板设置页是唯一写者，组合根在**锁定目标与规划跃迁**时读它决定可达层级
     * （`settings/UniverseDataSettings.kt`、`docs/design/virtual-body-mode.md`）。
     */
    val universeDataSettings = UniverseDataSettings(context)

    /**
     * 平板字号设置（三档：小 / 标准 / 大）。
     *
     * 与 [skyQuality] 同样放在宿主上：设置页写它、`SettingsTablet` 读它灌进
     * `TabletPanelDensity(fontScale = ...)`。**只影响平板面板的 sp**，
     * 星图桌沿面板与 HUD 有自己的字号体系。
     */
    val textScaleSettings = TabletTextScaleSettings(context)

    /**
     * 天体世界视界限（那圈太空黄实线）是否画出来。
     *
     * **只控制绘制**：限速（`WorldHorizon.speedCapKmPerSecond`）与贴到 1.15 倍壳强制
     * 退跃迁 / 超巡照旧生效 —— 设置项不许变成绕过飞控的后门（`first-principles.mdc` §四）。
     */
    val horizonRingSettings = WorldHorizonRingSettings(context)

    /**
     * 界面语言设置（中文 / English）。
     *
     * 与 [skyQuality] 同样放在宿主上：设置页写它，`TabletShell` 读它造一个改了
     * locale 的 `Context`（[com.spacetraveler.settings.localizedContext]），
     * 平板内所有 `tabletString(...)` 都从那个 Context 取文案 —— 切换立刻生效、不重启。
     * **只管玩家界面**：日志与调试读数仍按宿主语言（中文）走。
     */
    val languageSettings = AppLanguageSettings(context)

    /**
     * 注视方向平滑器（τ = 200 ms）。
     *
     * 判档用的是它的输出而不是原始头朝向：原始朝向叠着头姿抖动，直接判会让内容档
     * 在阈值上每帧翻转（ADR-0017 §3.3）。切注视分区 / 重新标定后要 [GazeDirectionSmoother.reset]。
     */
    private val gazeSmoother = GazeDirectionSmoother()

    /** 已经灌进场景的注视区半角（`null` = 关）；`null` 同时表示"还没灌过"。 */
    private var appliedGazeHalfAngleDeg: Float? = null

    /**
     * 世界级内容档的判定器（[WorldContentTierGate]）。
     *
     * 与 [gazeSmoother] 同类：纯领域对象放在组合根，每帧喂一次判档结果。
     * 切注视分区 / 重建场景后要 `reset()` —— 否则会带着上一套参数攒下的停留时间。
     */
    private val worldContentTierGate = WorldContentTierGate()

    /** 编辑器状态；房间扫描成功前为 null（面板显示扫描四态之一，见 [roomScanStatus]）。 */
    var state: PortholeEditorState? by mutableStateOf(null)
        private set

    /**
     * 房间扫描状态（四态：扫描中 / 就绪 / 无墙 / 无权限）。
     *
     * 与 [state] 分开：`state == null` 只说明"编辑器还没建"，而"为什么没建"必须能读出来
     * ——否则平板只能显示「正在扫描房间…」，失败后永远停在那行字（缺口 #3）。
     */
    var roomScanStatus: RoomScanStatus by mutableStateOf(RoomScanStatus.SCANNING)
        private set

    /**
     * 重试令牌：玩家每点一次「重新扫描」就 +1。
     *
     * `UniverseStage` 的扫描协程以它为 `LaunchedEffect` 的 key，令牌变化即重跑一次扫描。
     * 用令牌而不是回调：组合根不需要反向持有 `content` 层的 lambda，也不会因为重组丢回调。
     */
    var roomScanRetryToken: Int by mutableStateOf(0)
        private set

    /**
     * 当前场景用的是不是演示房间（[com.spacetraveler.room.DEMO_ROOM_SOURCE]）。
     *
     * 两处硬用途：① 界面 / 日志要说清"这不是你的房间"；② 演示房间**不读不写舷窗存档**
     * （否则真实布置会被演示几何改成悬浮，或在演示房间里被覆盖掉）。
     */
    var usingDemoRoom: Boolean by mutableStateOf(false)
        private set

    /**
     * 驾驶会话；房间扫描完成、确定船头朝向前为 null。
     *
     * 界面拿它当 `FlightControl` 用（只调 press / release / setAxis），
     * 不知道内部是 `FlightSession`，也不知道动力学参数。
     */
    var flight: FlightSession? by mutableStateOf(null)
        private set

    /** 驾驶 HUD 快照（约 10 Hz 更新，避免每帧重组面板）。 */
    var telemetry: FlightTelemetry by mutableStateOf(FlightTelemetry.IDLE)
        private set

    /**
     * 送进驾驶台的降落读数（与 [telemetry] 同频刷新）。
     *
     * 为什么单独一个属性、不塞进 [FlightTelemetry]：`navigation` 是纯领域层，
     * 为了转发一个降落读数去依赖 `landing` 包会形成领域环（2026-11-21 解除）。
     * 组装点本就在组合根这里，界面只读。
     */
    var landingReadout: LandingReadout? by mutableStateOf(null)
        private set

    /**
     * 平板的导航状态（主屏 ⇄ 舷窗应用 ⇄ 各子页）。
     *
     * 放在宿主而不是 Compose 的 `remember`：面板可能被平台重建，
     * 导航位置不能跟着丢（见 [TabletShellState] 的注释）。
     */
    val shell = TabletShellState()

    /** 已建好的编辑器场景（注册表 → 实体树）。 */
    private var scene: PortholeScene? = null

    /** 舷窗注册表（唯一写者）。 */
    private val registry = PortholeRegistry()

    /** 编辑会话。 */
    private val session = PortholeEditSession(registry)

    private var content: SpatialViewContent? = null
    private var scan: RoomScan? = null

    /**
     * `scene objects log` 是否开着（**按类别打印已实例化物体的状态**）。
     *
     * 默认关：它是取证工具，产品路径不该往 logcat 里写周期日志。
     */
    private var sceneObjectLogEnabled = false

    /** 周期日志的打印间隔（秒）；夹取范围见 `SCENE_LOG_MIN/MAX_INTERVAL_SECONDS`。 */
    private var sceneObjectLogIntervalSeconds = SCENE_LOG_DEFAULT_INTERVAL_SECONDS

    /** 上一次打印 `SCENE-LOG` 的时刻（`System.nanoTime`）；0 = 还没打过，下一帧立刻打一次。 */
    private var sceneObjectLogLastNanos = 0L

    /**
     * 扫描序号：每次"换一份房间数据"（真扫描 / 重试 / 演示房间）+1。
     *
     * 用它代替旧的"按来源字符串去重"：重试拿到的可能还是同一个来源（`mesh://…`），
     * 按来源判重会把新几何当成旧几何丢掉，表现是"点了重新扫描没反应"。
     */
    private var scanToken: Int = 0
    private var texture: TextureResource? = null
    private var catalog: StarCatalog? = null

    /** 深空星表（星系 / 星云 / 星团 / 星系团）：星空的一层，同时用于"船头目标"检索。 */
    private var deepSky: DeepSkyCatalog? = null

    /** 跃迁目标表（星系团 + 程序化成员）；`null` = 星表没到 / 没有带距离的团。 */
    private var warpTargeting: WarpTargeting? = null

    /**
     * 当前 [warpTargeting] 是不是由**星图星表**建出来的。
     *
     * 用途只有一个：星表比场景先到 / 后到都会发生，飞行会话又只认创建时那一张表，
     * 所以在建会话前必须确认"这张表是星表的"；不是就趁现在重建一次
     * （见 `ensureChartTargeting`）。降级表建成之后再也没有机会换掉。
     */
    private var warpTargetingFromChart: Boolean = false

    /**
     * 当前 [warpTargeting] 是**哪一份星图星表**建的（`null` = 不是星图表，或还没建）。
     *
     * 用途：`supplyAssets` 每次重组都会跑，靠它对"输入没变"下判断 —— 只要还是同一份星表、
     * 同一个虚拟天体开关，就不重建（BUG-0111：旧实现每次都重建 800 群，主线程 5 s+）。
     */
    private var chartTargetingBuiltFrom: ChartCatalog? = null

    /** 见 [chartTargetingBuiltFrom]：建表时「开启虚拟天体」的取值。 */
    private var chartTargetingVirtualBodies: Boolean? = null

    /** 窗外宇宙工厂；换星空贴图、施加天球旋转都要用到它。 */
    private var space: PortholeSpace? = null

    /**
     * 最近一帧贴地（T3）算出的「真上方向」在 Stage 系里的单位向量
     * （ENU 的 +Z 经 `look.enuToStage` 转过来）。
     *
     * 谁来写：`advanceTerrainBand` 每帧写一次；谁来读：`ring status` 只读指令，
     * 用于判断两条天空圈的轴到底朝向天顶还是脚下（2026-11-19 BUG-0145 取证）。
     * 非贴地时保留最后一帧的值，`ring status` 会同时打印是否贴地。
     */
    private var lastGroundUpStage: Vec3? = null

    /**
     * 最近一帧贴地（T3）算出的**地法线**在 Stage 系里的单位向量：
     * `skyToStage · 锚向`，即"天体中心 → 玩家"这条外法线转到 Stage 后的方向。
     *
     * ## 为什么它必须与 [lastGroundUpStage] 分开存
     *
     * 两者在数学上**必须逐位相等**（`上Stage` 与 `地法线Stage` 都表示同一个物理量），
     * 但它们走的是两条独立的推导链：
     * - [lastGroundUpStage] = `enuToStage · ENU(0,0,1)`，要经过 ENU 复合（`enuFromBody`）；
     * - 本值 = `skyToStage · 锚向`，只乘地形/星空用的那一个旋转。
     *
     * BUG-0145 第 2 次复现正是"两条链给出差 49.9° 的结果"，而当时的 `ring status`
     * 拿 `轴` 与 `上Stage` 相比 —— 轴本身就是由 `上Stage` 得来的，**自证恒等于 +1.000**。
     * 现在 `ring status` 同时打印两者的点积，用它作判据才不是自证。
     *
     * 谁来写：`advanceTerrainBand` 每帧写一次；谁来读：`ring status` 只读指令。
     */
    private var lastGroundNormalStage: Vec3? = null

    /**
     * 舱内那盏"中央恒星"平行光（B→A 光照方案的第二半）。
     *
     * 它照亮的是**房间里的 PBR 材质**（窗框、离墙玻璃、平板背板），不是窗外的天体：
     * 窗外那些是 impostor / Unlit，不吃光（KB：不需要光照就用 `UnlitMaterial`）。
     */
    private var systemLight: SystemLightRig? = null

    /** `light intensity` 调试覆盖（`null` = 按光度 / 距离自动算）。 */
    private var systemLightIntensityOverride: Float? = null

    /** `light dir` 调试覆盖的天球方向（`null` = 跟随恒星）。 */
    private var systemLightDirectionOverride: Vec3? = null

    /** 最近一次写进灯的方向 / 强度 / 颜色，只用于 `light status` 读数。 */
    private var systemLightReport: String = "未启用"

    /** 飞行姿态 → 天球旋转的唯一接线。 */
    private var skyRig: SkyFlightRig? = null

    /**
     * 近处星尘的流动模型（速度感的唯一来源）；**每扇窗一个场**。
     *
     * 它**不属于**天球：天球在无穷远、只在转向时转；星尘在近处、按船的平移/转向流动。
     * 每扇窗必须有独立的一份粒子状态，因为几何烘在**该窗的局部坐标**里
     * （见 `StarDustWindowFrame` 与 `StarDustRig` 的类注释）。
     */
    private var starDustRig: StarDustRig? = null

    /** 星尘网格原地替换的累计次数；[DEBUG_STAR_DUST_LOG] 打开时打进日志。 */
    private var dustMeshUpdateCount: Long = 0L

    /**
     * P0 距离测试图（`galaxy chart [on|off]`）：四块等张角、不同距离的板。
     *
     * 只由调试指令建（一次 `createWithMeshModel` 0.5–1.0 s），产品路径永远为 `null`。
     * 保持字段而不是每次现建：验 A/B 时要在**同一进程、同一曝光**下前后切显隐。
     */
    private var galaxyDistanceChart: GalaxyDistanceChart? = null

    /**
     * V3 深度精度图卡（`surface depth [on|off] [distance <m>]`）：一屏一个距离的三格共面对照。
     *
     * 只由调试指令建（距离烘在顶点里，换距离要重建），产品路径永远为 `null`。
     * 保持字段而不是每次现建：切显隐时不重建网格，A/B 才落在同一曝光下。
     */
    private var depthPrecisionChart: DepthPrecisionChart? = null

    /** 深度图卡当前的距离（米）；`null` = 还没建过（首次默认 1 km）。 */
    private var depthPrecisionChartDistanceM: Float? = null

    /** 深度图卡当前的判据方向（`true` = 蓝块在后、`null` = 还没建过）。换方向同样要重建。 */
    private var depthPrecisionChartNearBehind: Boolean? = null

    /** 深度图卡当前的宿主（`true` = 只挂房间容器、不迁宇宙世界、`null` = 还没建过）。换宿主同样要重建。 */
    private var depthPrecisionChartHostInRoom: Boolean? = null

    /** 深度图卡当前覆盖的三格间隔（米，`null` = 用 0.1 / 1 / 10 m 三档）。换间隔同样要重建。 */
    private var depthPrecisionChartSeparationM: Float? = null

    /**
     * T3 流式调度探针（`surface pin run`）：在设备上驱动 `TerrainStreamer` 跑生成 / 上传 / 常驻。
     *
     * 只由调试指令建（产品路径永远为 `null`）。按"容器换了就重建"处理：池子的实体挂在
     * 当前 `SpatialViewContent` 上，Stage 重建后旧容器已经死了（BUG-0091 的形态）。
     */
    private var terrainStreamProbe: TerrainStreamProbe? = null

    /** 当前探针绑在哪个容器上（`null` = 还没建）。容器换了就要换探针。 */
    private var terrainStreamProbeContent: SpatialViewContent? = null

    /** 探针用的作用域：探针跑一百多帧，必须活得比单条指令长。 */
    private var terrainStreamProbeScope: CoroutineScope? = null

    /**
     * T3 真几何地形 rig（切片 D）：`terrainRoot` + 槽池 + 流式，产品接线。
     *
     * 只由 [advanceSurfaceShellBand] 在进入贴地带时驱动；产品路径永远只有一个实例。
     * 宇宙世界重建时 rig 的 `universeWorld` 每次现取，`terrainRoot` 会自动重挂，不重建 rig。
     */
    private var terrainSurfaceRig: TerrainSurfaceRig? = null

    /** T3 地形 rig 的**后台生成**作用域（`Dispatchers.Default`）：625 顶点 × 噪声的 CPU 活不占主线程。 */
    private var terrainSurfaceRigBuildScope: CoroutineScope? = null

    /**
     * 最近一帧 T3 贴地带**正在用**的那份参数（出舱交接单）。
     *
     * ## 为什么在每帧的 T3 路径里记，而不是出舱时现算
     *
     * 出舱要保证"出舱后看到的山 = 舱内看到的那座山"（`docs/design/surface-world.md` I1）。
     * 现算会重新走 `terrainFieldOf(...)` / `SurfaceFrame(...)` 两次构造，只要任何一处参数漂移
     * 就会分叉；而这个字段记的就是**本帧 rig 绑定的对象**（`heightField` 是同一次 `attach` 的那份），
     * 所以交接的是同一个实例。
     *
     * 只由 [advanceSurfaceShellBand] 在 T3 接管成功后写（单一写者），出舱指令读一次。
     * `null` = 还没进过贴地带 ⇒ 不能出舱。
     */
    private var lastSurfaceHandover: SurfaceHandover? = null

    /**
     * 组合根注册的"切到地表 Stage"回调（**唯一**一处做 `closeStage()` → `openStage(Full)`）。
     *
     * 宿主持有全部飞行状态，但 Stage 导航句柄只有 Compose 侧拿得到
     * （与 `attachWindowNavigator` 同一条理由）。为空时出舱指令只回执"界面未就绪"。
     */
    var onEgressRequested: (() -> Unit)? = null

    /**
     * 舱内传送门圆盘（`design/egress.md` §3）。
     *
     * 首次 [sync] 建一次，[dispose] 关；圆盘的**摆放位与外观都不在本类里算** ——
     * 位由 `PortalPlacement` 给，外观由 `PortalLooks` 给，本类只提供三样输入：
     * 地板（`scan.admittedHorizontal(FLOOR)`）、头姿（`currentViewerPose()`）、停靠态。
     *
     * `null` = 还没建（`content` 未就绪 / 平台拒绝建网格）。没有门时舱内照常可跑。
     */
    private var egressPortalRig: EgressPortalRig? = null

    /**
     * 圆盘已经为**哪一份房间数据**摆过（`scanToken`）。
     *
     * 换房间 / 重新扫描 / 进演示房间都会让 `scanToken +1`，那时必须重摆 ——
     * 旧位置在新地板上可能是墙里、也可能是空气里。
     */
    private var egressPortalPlacedScanToken: Int = -1

    /**
     * 上一次摆放时是否已停靠。
     *
     * 设计 §3.2：默认位是"**降落后**玩家正前方 1.2 m"。所以 未停靠 → 停靠 这一跳要重摆一次；
     * 反过来（起飞）**不**重摆：门留在原地板上，与"门是可摆放的物体"一致。
     */
    private var egressPortalPlacedWhileDocked: Boolean = false

    /**
     * 上一次"没有地板可摆"的日志口径（`scanToken`）：避免每帧刷一行。
     *
     * `-1` = 还没打过；与 `egressPortalPlacedScanToken` 分开，是因为"没有地板"时
     * 后者会一直是旧值，用它做去重会漏掉"换了房间仍然没有地板"这一次。
     */
    private var egressPortalNoFloorLoggedScanToken: Int = -1

    /**
     * 地形自阴影（地平线图）的**运行期控制面**：`horizon <度>` 指令在这里写强制仰角。
     *
     * 它是显式字段而不是 `object` 单例（`modular-decoupling.mdc` §三）：写者只有本类的
     * 调试指令分支，读者只有 [BakedHorizonShadowSource]。产品路径从不写它（恒为 `null`）。
     */
    private val terrainHorizonControls = HorizonShadowControls()

    /** 地平线图数据源（唯一实例）：首次进入贴地带时建，之后一直复用（图随位移重烘）。 */
    private var terrainHorizonBakedSource: BakedHorizonShadowSource? = null

    /** 地平线图烘焙用的后台作用域：512² 采样 + 上凸包不占主线程。 */
    private var terrainHorizonScope: CoroutineScope? = null

    /**
     * 取地平线图数据源（首次调用时建）。
     *
     * 懒建的理由：产品里没进过贴地带就永远不需要烘焙，而 512² 的字节缓冲、
     * 后台作用域都是"进了地表才有意义"的东西。
     */
    private fun terrainHorizonSource(): HorizonShadowSource {
        terrainHorizonBakedSource?.let { return it }
        val scope =
            CoroutineScope(SupervisorJob() + Dispatchers.Default).also { terrainHorizonScope = it }
        return BakedHorizonShadowSource(controls = terrainHorizonControls, scope = scope)
            .also { terrainHorizonBakedSource = it }
    }

    /** T3 地形 rig 当前绑定的天体 label（换天体时重新 `attach` 重建高度场上下文）。 */
    private var terrainSurfaceRigBodyLabel: String? = null

    /**
     * T3 地形 rig 当前用的**载体路径**（`SURF-12`）。
     *
     * 只用于判断"路径换了要不要换 rig"：槽位池在构造时按数量建好，不能热改。
     * `null` = 还没有 rig。
     */
    private var terrainSurfaceRigPath: TerrainPath? = null

    /**
     * T3 所有权锁存（BUG-0160 根因 D）：第一次接管要凑够内环 `3 × 3`，
     * 之后只要还有块在画就守住 —— 否则下降时换 LOD 会让 `在画` 在 8↔9 之间抖，
     * 每一抖都整层换画法（T2 窗面 / 地形块 / 天空穹顶一起进出），实测一次停靠跳 5 次。
     */
    private val terrainTakeoverLatch = TerrainTakeoverLatch()

    /**
     * 上一帧 T3 地形块**是否真的在上屏**（`TerrainSurfaceRig.publishingVisible` 的回读）。
     *
     * 为什么要自己记一份：`preloadOnly` 只说明"门关了"，不说明"上一帧还在画"。
     * 起飞侧的退层交接只对"从画到不画"这一条边沿成立；本来就在预装配带里待着的帧
     * 直接不上屏即可（没有旧层可退）。
     */
    private var terrainPublishedLastFrame: Boolean = false

    /**
     * 起飞退层交接的起始时刻（纳秒；`0` = 当前没有交接）。
     *
     * ## 它治的是什么（BUG-0160 复现 #7）
     *
     * 上升穿过接管高度（地球 545 m）时，视距门当帧变假。旧实现立刻
     * `setPublishingVisible(false)` 把 47 块地形一帧收掉，而 T2 窗面刚从 0 开始淡入
     * （接管时 `hideSurfaceView` 把斜坡 `snapTo(0)`）——于是有 0.45 s 两层都不满，
     * 观感是"窗外闪一下"。
     *
     * 现在按 KSP / Cesium 的同一条规则：**新层先就位 → 旧层后退休**。
     * 交接期间地形继续上屏当背板，直到 [PortholeSpace.surfaceViewCoverage] 报盖满
     * （或超时，见 [TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS]）。
     *
     * 只被 `advanceTerrainBand` 写，只被它读（单一所有者）。
     */
    private var terrainExitHandoverSinceNanos: Long = 0L

    /**
     * 退层交接是否进行中（供调用方决定"要不要收起天空穹顶"）。
     *
     * 交接期间地形与天空都还在画，所以调用方**不能**执行 `hideSkyDome` 那五连收 ——
     * 否则背板上只剩星空，交叉期的混合会变成"蓝 + 黑"。
     */
    private val terrainExitHandoverActive: Boolean
        get() = terrainExitHandoverSinceNanos != 0L

    /**
     * T3 地形 rig 上一次 `attach` 用的**太阳方向**（天体坐标）。
     *
     * 太阳方向在 `attach` 时写进每块的着色器参数与顶点雾色，只在首次上传时生效一次；
     * 所以它一变就必须重建（`sun phase` 换日面 / 夜面）。产品里同一颗天体的太阳方向恒定。
     */
    private var terrainSurfaceRigSunDirection: DoubleVec3? = null

    /**
     * 「表面世界拆场」倒计时（秒；`null` = 没有排队中的拆场）。
     *
     * ## 为什么不一出带就立刻拆（2026-11-25）
     *
     * 出带有两种：**真的离开了这个天文尺度**（跃迁 / 飞出星系 / 在系内飞远），
     * 与**几帧内的抖动**（交接门回差、转头让窗面覆盖判据翻转、视距判据卡在边界）。
     * 后者如果也拆，就会在"站在地面原地转头"时反复付 36 块地形的重建代价
     * （`createWithMeshModel` 约 0.5 s/块，`BUG-0049` 第 19 次）。
     *
     * 所以：出带只**排队**，[SURFACE_TEARDOWN_DELAY_SECONDS] 秒后仍在带外才真拆；
     * 期间回到带内就取消。排队是"最多晚 2 s 拆"，不是"可能不拆"。
     */
    private var surfaceTeardownCountdownSeconds: Double? = null

    /**
     * T3 当前锚点的**子点方向**（天体固定系单位向量；`null` = 本帧没有 T3 贴地）。
     *
     * 它是 `sun phase` 覆盖仰角时唯一正确的"当地天顶"（[PortholeEditorHost.landingSunZenithBody]
     * 只在调试摆位路径写入，冷启恢复停靠态时仍是初值 `(0,0,−1)` ⇒ 实测 `sun phase 45`
     * 落到仰角 −48.9°）。真值只有一个：T3 实际用的 `frame.anchorDirection`。
     */
    private var terrainSunZenithBody: DoubleVec3? = null

    /** T3 地形帧计数（节流诊断日志用，每 [TERRAIN_LOG_EVERY_FRAMES] 帧打一行）。 */
    private var terrainDebugFrameCounter: Int = 0

    /**
     * 本帧 T3 被拒的**原因签名**（`null` = 上一帧没有拒过）。
     *
     * `advanceTerrainBand` 每帧都会被调用，视距不够 / 非岩质 / 高度场为空这几条会把
     * 同一行日志打成 30 行/秒 —— 玩家在 25 km 高度悬停时能无限刷下去，把
     * `SURFACE-GATE` / `SURFACE-EXIT` 这类真正要看的东西淹掉（BUG-0128 同一类问题，
     * 2026-11-18 模拟器实测：8 s 内数百行）。
     *
     * 只在**签名变化**（换原因 / 换天体）时打一行，重试期间静默；接管成功后清空，
     * 下一次被拒会重新打一行。签名里**不带高度**：高度每帧都在变，带进去就退化成逐帧。
     */
    private var terrainGateRejectKey: String? = null

    /**
     * 门外预装配的**状态签名**（`null` = 上一次报的不是预装配）。
     *
     * 与 [terrainGateRejectKey] 同一套节流口径：只在"天体 / 装完没有"变化时打一行
     * `T3-PRELOAD`。预装配带里每帧都走同一条分支，逐帧打会刷屏。
     *
     * 为什么必须能读到这一行：丙（抬接管高度）把接管点推到 545 m 之后，"门外有没有
     * 装好"成了"接管时会不会黑窗 / 要不要等"的唯一判据；没有这行就只能靠
     * `T3-POOL` 的总耗时反推，看不出是"没开始装"还是"装到一半"。
     */
    private var terrainPreloadKey: String? = null

    /**
     * 当前场景的**天球半径**（米）：建 `PortholeSpace` 时定下，地面天空穹顶按它算半径。
     *
     * 不能直接读 `PORTHOLE_SKY_RADIUS_M`：调试开关 `DEBUG_SKY_RADIUS_M` 会把实际半径
     * 放大到 `DEBUG_SKY_RADIUS_M` 那一档（当前 1 km），穹顶必须跟着那一档走
     * （否则要么被背景球遮住、要么盖住星点）。
     */
    private var portholeSkyRadiusM: Float = PORTHOLE_SKY_RADIUS_M

    /**
     * T2 曲壳带 / T3 地面的几何与外观装配（含两个穹顶模型的缓存）。
     *
     * 只注入地形途径：本类要算的判据与着色器参数都只依赖"本帧天体表 + 船位 + 行星系"，
     * 途径是唯一需要组合根决定的东西（调试开关 + 真实高程资产）。见 `SurfaceBandAssembly.kt`。
     */
    private val surfaceBands = SurfaceBandAssembly { bodyName, body ->
        terrainReliefFor(bodyName, body)
    }

    /** 距离上一次星尘状态日志的秒数（调试日志节流用）。 */
    private var dustLogElapsedSeconds: Float = 0f

    /**
     * 上一帧**船头轴**在 Stage 坐标里的方向（`A · (−Z)`，即锚点模型 / 未来飞船模型的机头）。
     *
     * 只用于日志取证：前进时各窗的"流向·窗外"应当有确定的符号（见 [logStarDustState]）。
     */
    private var dustNoseStageDirection: Vec3? = null

    /**
     * 座舱抖动状态机（换挡 / 启停）。
     *
     * 它**不属于**飞行域：抖动不改变任何飞行状态，只是窗外宇宙的一层相对运动。
     * 所以放在组合根，由 [advanceFlight] 在"这一帧发生了换挡 / 启停"时触发。
     */
    private val cockpitShake = CockpitShake()

    /** 上一帧的前进速度（km/s）：用来判"0 速度 ↔ 低速"的边沿。 */
    private var previousForwardSpeedKmPerSecond: Double = 0.0

    /**
     * 本帧有"退出跃迁抵达"，抖动要用 `WARP_EXIT`（AC）而不是档位切换（BD）。
     *
     * 由 [handleWarpExit] 置位、[updateShake] 消费：抵达会强制把档位落回超巡，
     * 若按档位切换触发，玩家看到的抖动就变成"换挡顿挫"而不是"退出跃迁"。
     */
    private var pendingArrivalShake: Boolean = false

    /** 上一次已经为它触发过抖动的档位迁移；防止同一迁移每帧重复触发。 */
    private var lastShakenTransition: TierTransition? = null

    /**
     * 最近一次抵达的**行星系**（`null` = 还没到过行星系，或到的是星系 / 星系团）。
     *
     * ## 为什么缓存这一份
     *
     * 三处要用同一份：窗外天体层（[PortholeSpace.showSkyBodies]）、
     * 跃迁面板的"已抵达"小节、日志。每处自己去生成一次会得到三个对象，
     * 一旦生成参数不一致就会出现"面板说 4 颗、天上画 5 颗"。
     */
    private var arrivedSystem: PlanetarySystem? = null

    /**
     * 抵达**星系 / 星系团**时面板上那一行摘要（`null` = 当前抵达的不是这两个层级）。
     *
     * 行星系的摘要由 [arrivedSystem] 自己给出（`PlanetarySystem.summary()`），
     * 这里只补"没有行星系、但仍然要告诉玩家我在哪"的那一半。
     */
    private var arrivalHeadline: String? = null

    /** 已挂到窗外的那批天体（场景重建后要重新挂一次，不必再生成）。 */
    private var arrivedBodies: List<SkyBody> = emptyList()

    /**
     * 当前窗外已经应用的**天空剖面**；`null` = 还没应用过（开局第一次）。
     *
     * 用它去重：剖面只在**层级变化**时切一次，不是每帧比较。
     * 切换本身要走背景闪光（`requestSkySwap`），所以这个值在**请求时**就写，
     * 不等到盖满那一帧 —— 否则 0.3 s 窗口内的第二个事件会重复请求一次。
     */
    private var appliedSkyProfile: SkyProfile? = null

    /**
     * [appliedSkyProfile] 为程序化档时，天图对应的是哪个星系。
     *
     * 为什么剖面之外还要记 id：从 A 星系飞进 B 星系，剖面**还是程序化档**，
     * 但天必须换一张。只比 `appliedSkyProfile` 会让第二次抵达保留 A 的星空 ——
     * 那是最难发现的一类错误（窗外看着"挺正常"，只是不在这个星系里）。
     */
    private var appliedProceduralGalaxyId: String? = null

    /**
     * 程序化档**当前绑定**的那张 GPU 天图（本类拥有）。
     *
     * 与母星系天球贴图分开持有：那张图的所有权在调用方（同一张还给穹顶用），
     * 这张只给舷窗用，所以离开程序化档时由本类 `close()`。
     */
    private var proceduralSkyTexture: TextureResource? = null

    /** [proceduralSkyTexture] 对应哪个烘焙订单键（[GalaxySkyBakeOrder.key]）；`null` = 还没绑过。 */
    private var proceduralSkyKey: String? = null

    /**
     * 天球跟随的决策层（只在程序化档生效）。
     *
     * 母星系档窗外是离线全景贴图，跟随要靠离线观察者网格（方案 §3.4 / Q1=B），本轮还没做；
     * 所以只在程序化档 [SkyFollow.enter]，其余档一律 [SkyFollow.leave]。
     */
    private val skyFollow = SkyFollow()

    /** 上一帧的累计飞行里程（光年）：只用于 `sky follow status` 读数，避免为了打印多传一个 session。 */
    private var lastOdometerLightYears: Double = 0.0

    /** 程序化档正在等哪一张天图（后台烘焙中）；`null` = 没有在等。仍是星系 id：抵达按"进入点"那张。 */
    private var pendingProceduralGalaxyId: String? = null

    /**
     * 已经因**天图烘不出来 / 绑不上去**而改过黑底的星系 id。
     *
     * 只用来把日志打成一次性（每帧重试同一个失败星系会刷屏），不参与渲染判据 ——
     * 渲染判据始终是 `GalaxySkyTextureCache.hasFailed` 与 `proceduralSkyRetryKey`。
     */
    private var droppedProceduralGalaxyId: String? = null

    /**
     * 天图注册失败过的订单键（本次舞台生命周期内不再重试）。
     *
     * 不加这个的话，池子不足时每一帧都会 `TextureResource.create` 失败一次：
     * 按 72 Hz 刷日志，还会反复申请失败，把真正需要内存的路径拖得更慢。
     * 失败后保留当前底图（通常是母星系那张），窗外仍然是能看的天空。
     */
    private var proceduralSkyFailedKey: String? = null

    /**
     * 程序化天图的换底是否**已排进**闪光队列。
     *
     * 闪光要 0.3 s，而帧循环每帧都会检查"待换的天图就绪了吗"：
     * 不记这个标记就会在等待期间每帧请求一次，把"背景切换被拒"刷满日志
     * （实测 2 行/0.3 s）。被放弃时由 `onAbandoned` 复位。
     */
    private var proceduralSkySwapQueued: Boolean = false

    /**
     * 已经**处理过**的那个落点行星系 id（抵达前的门）。
     *
     * ## 它是什么
     *
     * 跃迁还剩 30 s 以内时，[FlightSession.predictedLanding] 会给出"接下来要落到哪个
     * 行星系"；本类据此**提前**生成并挂上那套天体。处理完 = 这一行被写上 id
     * （装好了，或者确认"这套天体画不出来、放行"）。
     *
     * ## 为什么它同时是"就绪探针"
     *
     * `FlightSession` 的 `arrivalReadiness` 读的就是这个字段（`== landing.system.id`）。
     * 用字段而不是回调，是为了让"好了没有"只有**一个**可读事实：
     * 处理落点的地方写它，判就绪的地方读它，中间没有第二个状态机。
     *
     * ## 为什么"画不出来"也算处理过
     *
     * 如果生成失败还坚持不开门，倒计时永远不出现、飞船会悬在"剩余 0 s"上，
     * 看起来像卡死。宁可窗外没有天体（`showArrivalOf` 会写"结构里没有可落的天体"），
     * 也不要让玩家动不了。
     *
     * 抵达 / 空中退出时会被改掉：抵达后它就是刚落到的那个系统；空中退出清 `null`
     * （虚空里没有加载好的天体，下一次跃迁要重新预加载）。
     */
    private var preloadedSystemId: String? = null

    /**
     * 落点天体后台预加载（门 1）。
     *
     * Ready/Failed 后写 [preloadedSystemId]；主线程只 bind，不在飞行帧里同步生成。
     */
    private val arrivalBodyPreload = ArrivalBodyPreload()

    /**
     * 渲染分级泵（方案 `docs/design/render-target-tiers-and-leg-pacing.md` §10 第 6 步）。
     *
     * ## 它负责什么
     *
     * 每帧把"窗外正在画的天体表"（[arrivedBodies]）＋眼位前向喂给
     * `RenderTargetClassifier`，得到主 / 次 / 背景角色，再按四条上限定层级，最后用
     * `LoadPipeline` 排建件队列。它**不建任何实体** —— 建件仍在 `PortholeSpace`，
     * 本泵只回答"每个目标该画到哪一档"。
     *
     * ## 为什么独立成类而不是写在这里
     *
     * 本类已经两万行，再塞"每帧分类 + 滞回 + 队列 + 探针"会让它同时承担三种能力
     * （`modular-decoupling.mdc` §二）。纯 Kotlin 的那一份在 `universe/RenderTierPump.kt`，
     * 这里只做平台侧的取样与落日志。
     *
     * ## 迁移开关
     *
     * `render tiers off` 之后本泵输出空表，`isArrivalReady` 回答 `null`，
     * 调用方完整退回"按角径单一判定"的旧实现（评审 R18）。
     *
     * ## 分级装载现在真的接线了（2026-11-26 本轮）
     *
     * 旧注释（`buildsPerTier = false`）的理由是"按层建件器尚不存在 ⇒ 队列永远等不到
     * 回调"。现在两件事都已落地：
     *
     * 1. `LOW` 档（2°–12°）走 `SphereProxy` 低模球，与 `PROXY` 共用同一条建件路径；
     * 2. `PortholeSpace.drawnTierPlan` **逐天体**记录"这一帧实际画到了哪一档"
     *    （`WORLD` / `SHELL` / `PROXY` / `LOW` / `PLATE`），组合根只在**变化时**转发给
     *    `reportDrawn`；真正建失败的那几颗走 `failedTierPlan` → `reportFailed`。
     *
     * ## 抵达门仍然是数据层（刻意如此）
     *
     * `setLegLoadReadyProbe` 回答的是"目的地装好了没有"，而跃迁途中目的地**还不在窗外**
     * （窗外是出发系统）⇒ 泵的逐天体就位表里根本没有它。拿泵回答这一问会永久 `false`，
     * 把装载段卡死。所以抵达门继续问 `ArrivalBodyPreload`；泵的就位事件服务的是
     * **装配窗口**（抵达表演期间按天体热替换 / 降级），那是下一轮的事。
     */
    private val renderTierPump: RenderTierPump = RenderTierPump(buildsPerTier = true)

    /**
     * 上一次转发给分级泵的"实际档位"（`天体 id → 层级`）。
     *
     * 只报变化：同一档每帧重复报会让流水线每帧刷新闲置计时（无害但没意义），
     * 更重要的是把日志变成"每次换档一行"。
     */
    private val lastReportedDrawnTier = HashMap<String, RenderTier>()

    /** 已经报过失败的 `天体 id｜层级`（同一次失败只报一次；修好换档后可以再报）。 */
    private val reportedTierFailures = HashSet<String>()

    /**
     * `PACE` 探针的节流闸门（BUG-0206）。
     *
     * 节奏文本里带 `%.1f` 的秒数与科学计数法的光年数，**每帧都不同**。
     * 未接闸门时一条 100 s 航段实测打出 1000+ 行（70 s / 1080 行），把 logcat 环缓冲冲掉。
     * 现在：语义状态（相位 / 档位 / 入场级别……）一变立刻一行，否则每 5 s 补一行进度。
     */
    private val paceTraceGate = PaceTraceGate()

    /**
     * 系内超巡语义船位；`null` = 不在行星系旁或尚未到站初始化。
     */
    private var systemCruise: SystemCruiseState? = null

    /** 到站时主星天球方向（超巡重算窗外排布用）。 */
    private var cruiseStarDirection: Vec3? = null

    /**
     * 飞行存档（P1-A7）：重启后把船放回上一轮的层级 + 船位 + 锁定目标。
     *
     * ## 为什么是"写最小重启状态"而不是整份会话
     *
     * 会话里有几十个派生量（档位时间线、扑面进度、轨道环缓存……），存下来必然与
     * 生成器的新一轮计算结果打架。这里只存**重启后无法重算的那几样**：
     * 层级、全局位置、系内船位、姿态、锁定。其余一律由生成器 / 组合根按这几样重算。
     *
     * ## 写盘时机
     *
     * 层级变化当场写；其余每 [FLIGHT_SAVE_INTERVAL_SECONDS] 一次（见
     * [persistFlightIfDue]）。不做"每帧写盘"：`SharedPreferences` 是一次同步 IO。
     */
    private val flightSaveStore: FlightSaveStore = FlightSaveStore(appContext)

    /**
     * 舷窗布置存档（缺口 #1）：重启后恢复墙上的窗数与位置。
     *
     * 与 [flightSaveStore] 分开一个偏好文件：飞行存档和"房间布置"是两个主题，
     * 清一个不该连带清掉另一个（调试 `save clear` 只清飞行存档）。
     */
    private val portholeStore: PortholeStore = PortholeStore(appContext)

    /**
     * 航线草稿存档（缺口 #4）：重启后导航页里还是上次编好的那条航线。
     *
     * 与 [portholeStore] / [flightSaveStore] 分开一个偏好文件：航线、房间布置、飞行存档
     * 是三个主题，清一个不该连带清掉另一个。**只存草稿，不存执行进度** ——
     * 重启后不会自动起飞（见 `RoutePlanStore` 的说明）。
     */
    private val routePlanStore: RoutePlanStore = RoutePlanStore(appContext)

    /**
     * 星图书签 / 最近访问存档（缺口 #20）。
     *
     * 与 [routePlanStore] 分开一个偏好文件：书签、航线草稿、房间布置是三个主题，
     * 清一个不该连带清掉另一个。**只存"哪些目标"**，不存锁定 / 航段状态 ——
     * 重启后不会自动锁定或起飞（与航线草稿同一套纪律）。
     */
    private val starMapNavStore: StarMapNavStore = StarMapNavStore(appContext)

    /** 本轮是否已经尝试过从存档恢复（只试一次：恢复失败就装默认窗，不再反复读盘）。 */
    private var portholeRestoreAttempted: Boolean = false

    /** 注册表自上次落盘以来是否变更过。 */
    private var portholeSaveDirty: Boolean = false

    /** 距离上次落盘的秒数（变更后累计，到 [PORTHOLE_SAVE_INTERVAL_SECONDS] 才写）。 */
    private var portholeSaveElapsedSeconds: Float = 0f

    /** 是否已经挂过注册表的落盘监听（`sync()` 可能被重复调用，监听只能挂一次）。 */
    private var portholePersistenceAttached: Boolean = false

    /**
     * 最近一次房间扫描得到的全部承载面。
     *
     * 为什么要在宿主留一份：`sync()` 里它是局部变量，而调试指令（`porthole list` /
     * `porthole attach`）与平板换墙按钮需要它把"方位 / 平面 id"翻译回 `HostPlane`。
     * 它是**扫描结果的只读快照**，不随窗的编辑变化。
     */
    private var roomSurfaces: RoomSurfaceSet? = null

    /** 上一次写盘时的层级；`null` = 还没写过。 */
    private var lastSavedAddress: BodyAddress? = null

    /**
     * 上一次真的写下去的那份存档。
     *
     * 站着不动（速度 0、姿态不变）时每 3 s 写一次完全相同的文本纯属浪费
     * `SharedPreferences.commit()` 的同步 IO；靠它跳过"内容没变"的那一轮。
     */
    private var lastWrittenSave: FlightSave? = null

    /**
     * 上一次"跳过写盘"的原因（`null` = 上一次是成功写盘 / 还没试过）。
     *
     * 只用来把日志从"每 3 s 一行"压成"跳过原因变了才说一句"：
     * 跃迁途中每 3 s 都跳过，刷屏会盖掉真正有用的行。
     */
    private var lastSaveSkipReason: String? = null

    /**
     * 待恢复的锁定目标 id（星表还没就绪时先挂在这里）；`null` = 没有待办。
     *
     * 存档里的锁定可能是 `chart:group/…` 这类**星表目标**，而星表 1.8 MB 是后台解析的：
     * 场景重建时可能还没就绪，`chartTargetById` 查不到。直接放弃会让玩家重启后丢锁定，
     * 所以留一个待办，星表就绪后补锁一次（见 [retryPendingLockRestore]）。
     */
    private var pendingLockRestoreId: String? = null

    /** 待办已等待的游戏秒数（超过 [FLIGHT_SAVE_LOCK_RETRY_TIMEOUT_SECONDS] 就放弃并记日志）。 */
    private var pendingLockRestoreSeconds = 0f

    /** 距上次写盘累计的游戏秒数（暂停 / `deltaSeconds == 0` 不累加）。 */
    private var flightSaveElapsedSeconds = 0f

    /**
     * 上一次"是否已飞出母星系"（`null` = 还没判过）。
     *
     * 返航目标只在跨界那一帧换一次（见 [updateHomeReturnTargets]）：每帧重建
     * `WarpTargeting` 会让锁定 / 检索器缓存每帧失效。
     */
    private var homeReturnOutside: Boolean? = null

    /**
     * 开局目标表里那两条"母星系 / 太阳系"目标。
     *
     * 飞出母星系后 [HomeReturnTargets] 会把它们换成**指向原点**的动态目标；
     * 回到母星系时没有这份备份就只能把它们整条删掉（回到原点反而锁不到家）。
     */
    private var baseHomeTargets: List<WarpTarget> = emptyList()

    /**
     * 航线导航请求正在飞向的天体标签（A2，2026-11-22）；`null` = 没有导航任务。
     *
     * **单一所有者**：只有 [requestWaypointApproach] 写它、[cancelWaypointApproach] /
     * 到达那一帧清它。它只驱动"转向 + 档位 + 杆位"三个**意图**，
     * 船位仍由 [advanceSystemCruise] 按既有积分推进（不摆位）。
     */
    private var waypointApproachLabel: String? = null

    /**
     * 当前航点的**到达距离**（天体半径的倍数）；`0` = 产品的接近壳（半角 72.5°）。
     *
     * 由 [ShipWaypoint.standoffMultiple] 写入：`FLYBY` 航点要求停在天体外面
     * （土星光环外缘 2.27 R，飞越距离 8 R），不写这一项就会按接近壳飞、
     * 从环内部穿过去。`LAND` 航点恒为 0，行为与旧版逐位相同。
     */
    private var waypointStandoffMultiple: Double = 0.0

    /**
     * 跃迁出航绕行的状态机（需求 2026-11-30）。
     *
     * 有状态的原因见 [DepartureCourse]：进 / 出用两个阈值构成滞回，且锁定"只绕同一颗"。
     * 本字段只被 [advanceWarpDepartureClearance] 推进。
     */
    private val departureCourse = DepartureCourse()

    /**
     * 本帧是否正在为"跃迁射线清空"绕行。
     *
     * 升档锁必须把它算进去：不锁的话船会在射线仍被挡住时进入跃迁充能，
     * 与"先绕行、再开始跃迁"直接矛盾。它由 [advanceWarpDepartureClearance] 每帧写。
     */
    private var departureDetourActive: Boolean = false

    /** 出航绕行日志的上一行时间（纳秒）；0 = 本段还没打过。 */
    private var departureLogNanos: Long = 0L

    /**
     * 已经到达的天体标签：进入目标天体的接近壳那一帧写一次，下一个导航任务开始时清空。
     *
     * 与 [waypointApproachLabel] 分开：到达之后要立刻**停手**（不再转向 / 推杆），
     * 而"到过哪里"还要留给遥测判定（`ShipTelemetry.arrivedBodyLabel`）。
     */
    private var waypointArrivedLabel: String? = null

    /** 导航转向日志的上一行时间（纳秒，`System.nanoTime`）；0 = 本段还没打过。 */
    private var waypointSteerLogNanos: Long = 0L

    /**
     * "天体几何暂缺"这段连续缺失的起点（纳秒）；0 = 当前不缺。
     *
     * 只用来实现 [WAYPOINT_GEOMETRY_MISS_GRACE_SECONDS] 的容忍窗口：
     * 启动当帧天体表常还没重建完，一次瞬时缺失不许把整条航点的导航意图作废
     * （2026-11-30 现场：`route start` 后第一帧缺几何 ⇒ 航线永久停在 SEEKING）。
     */
    private var waypointGeometryMissSinceNanos: Long = 0L

    /**
     * 本帧"船到导航目标**球心**"的距离（AU）；`NaN` = 本帧没有导航任务或拿不到几何。
     *
     * **单一所有者**：[advanceWaypointApproach] 每帧写它；`readTelemetry` 只读。
     * 之所以在这里缓存而不是让遥测再算一遍：天体中心表每帧只算一次
     * （`SystemSkyFromCruise.planetCentersLocalAuDouble`），重复算会把主线程时间翻倍。
     * 航线执行器用它判"还在不在靠近"（`ShipTelemetry.targetDistanceAu`）。
     */
    private var waypointDistanceAu: Double = Double.NaN

    /**
     * 航线航点请求的**落点纬度**（度，北正）；`NaN` = 这一段没有指定落点。
     *
     * 单一所有者：[requestWaypointApproach] 写、[cancelWaypointApproach] /
     * 降落完成 / 起飞完成清。航线 `RouteTarget` 的经纬度就是靠它进入降落的
     * —— 修 BUG-0191：以前只读了天体标签，落点被丢弃，`requestLanding`
     * 只能在船当时正下方落地（相差可达上百经度）。
     */
    private var waypointTargetLatitudeDeg: Double = Double.NaN

    /** 航线航点请求的**落点经度**（度，东经正，`[0,360)`）；`NaN` = 没指定落点。 */
    private var waypointTargetLongitudeDeg: Double = Double.NaN

    /**
     * 落点方向（天体固定系单位向量，船所在天体的固定系）；`null` = 没指定落点。
     *
     * 与两个角度字段同源：由 `EarthSkin.directionOfLatitudeLongitudeDeg` 从角度算出来，
     * 不在每帧重算（角度 → 方向是纯几何，算一次就够）。对准与日志都读它。
     */
    private var waypointTargetDirectionLocal: DoubleVec3? = null

    /**
     * 背面落点绕行航路的**状态机**（门 / 段数的唯一所有者，逻辑在 `autopilot/DetourGates.kt`）。
     *
     * 这里只留一个实例；什么时候清、什么时候换段都在 `DetourCourse` 里判，可 JVM 单测。
     */
    private val waypointDetour = DetourCourse()

    /**
     * 当前绕行门在**系内局部坐标**里的绝对位置（AU）；`null` = 没有门。
     *
     * 用途：喂给接近走廊（[ApproachCorridor]）当"虚拟天体"。
     *
     * 为什么必须给：走廊只限"往天体收"的闭合速度；门在天体**外侧**，从壳内飞向门是
     * **往外**飞，完全没有限速。模拟器实测（2026-11-25）船跨过 `2×接近壳` 就翻超巡
     * 26 246 888 km/s，40 081 km 处的门一帧就飞过去了（1 s 后已到 0.00034 AU，
     * 3 s 后 0.40 AU）。把门当成"目标点"喂进同一条 10 s 到站限速律之后，
     * 绕行段变成一段看得见的指数逼近，而且不新增任何控制律。
     */
    private var waypointCorridorGatePointAu: DoubleVec3? = null

    /**
     * 当前**瞄准点**在系内局部坐标里的绝对位置（AU）；`null` = 没有在飞航点。
     *
     * 绕行门、落点壳点、球心都可能成为瞄准点，所以它比 [waypointCorridorGatePointAu] 更宽：
     * 那一项只给"门当虚拟天体"的闭合限速用，这一项给"到瞄准点的**总步长**"限速用。
     * 见 [ApproachCorridor.cappedStepTowardAim]：超巡速度与船头刚性耦合，拐弯在大速度下
     * 就是瞬移，只压"往天体收"的分量挡不住转身那几秒（实测 2 s 飞了 0.16 AU）。
     */
    private var waypointAimPointAu: DoubleVec3? = null

    /** 本航点已经飞过的绕行段数（0 = 不需要绕行）；只给读数与日志用。 */
    private val waypointCorridorLegsFlown: Int
        get() = waypointDetour.legsFlown

    /** 正在飞的门方向；`null` = 当前没有绕行段。 */
    private val waypointCorridorGateDirection: DoubleVec3?
        get() = waypointDetour.gateDirectionUnit

    /** 绕行状态清零：换航点 / 取消 / 到达时调用（门与段数一起清，避免读到上一个航点的段数）。 */
    private fun clearWaypointCorridor() {
        waypointDetour.reset()
        waypointCorridorGatePointAu = null
        waypointAimPointAu = null
    }

    /** 落点对准日志的上一行时间（纳秒，`System.nanoTime`）；0 = 本段还没打过。 */
    private var waypointAlignLogNanos: Long = 0L

    /** 垂直段剖面探针的上一行时间（纳秒）；0 = 本段还没打过（BUG-0207 取证）。 */
    private var descentProfileLogNanos: Long = 0L

    /** 垂直段剖面探针上一次采样的离地高度（米）；`NaN` = 还没有上一帧（首帧算不出实测速度）。 */
    private var descentProfilePreviousAltitudeM: Double = Double.NaN

    /** 垂直段剖面探针上一次采样时的 `System.nanoTime`（纳秒）；0 = 还没有上一帧。 */
    private var descentProfilePreviousNanos: Long = 0L

    /**
     * 连续第几次判定为"偏慢 / 不动"（BUG-0207）。
     *
     * 为什么要连续计数：单帧的比值会受帧率抖动影响，只有**连续两次**都偏慢才值得额外打一行
     * `LANDING-PROFILE: 告警`。达到 [DESCENT_PROFILE_ALERT_STREAK] 后每行都带"告警"，并在
     * 复位时把次数写进日志 —— 这样"降了 100 s 却只走了 36 m"在日志里是可数的，不是印象。
     */
    private var descentProfileSlowStreak: Int = 0

    /**
     * 本采样窗口内**最长的一帧**（秒）。
     *
     * 采样式 1 Hz，窗口里通常有 20–30 帧；只记"最后一帧"会漏掉窗口中间那次长帧。
     * 长帧意味着位置一次走掉很多，秒速这个量在这个窗口里不成立（见
     * `DescentProfileProbe.FRAME_JUMP_SECONDS`）。每打一行就清零。
     */
    private var descentProfileWindowMaxFrameSeconds: Double = 0.0

    /**
     * 上一采样窗口里最长的一帧（秒）。
     *
     * 为什么要留一份：位置是**帧末**才被摆过去的，所以"长帧摆过去的那一截位移"会落在**下一
     * 个**采样窗口里。只看本窗口会把那截位移算成"这一秒飞了 1000 m/s"。因此判定要用
     * `max(本窗口, 上一窗口)`，再往下传一代。
     */
    private var descentProfilePreviousWindowMaxFrameSeconds: Double = 0.0

    /**
     * 本帧落点对准的**剩余大圆距离**（米）；`NaN` = 没有请求落点 / 没在接近。
     *
     * 由 [advanceSurfaceApproach] 每帧写（它是这个量的唯一计算处），[hostShipOperations] 的
     * `readTelemetry` 读走，交给航线执行器做"下降段有没有进展"的判据（BUG-0197）。
     * 不做成每帧重算：那要在遥测路径上再走一次 `GroundTrackAlign.arcDistanceM`，
     * 而两者必须是同一个数。
     */
    private var lastSurfaceAlignErrorM: Double = Double.NaN

    /** 当前驻留的行星系（超巡刷新窗外用）。 */
    private var cruiseSystem: com.spacetraveler.universe.PlanetarySystem? = null

    /**
     * 到站落点距（AU）：引力井限速与径向压缩的参照。
     *
     * 与 [SystemCruiseState.dockedAt] 用的是同一个数；空中退出后清掉。
     */
    private var cruiseArrivalDistanceAu: Double = 0.0

    /**
     * 抵达扑面：起点 / 终点的观测距（AU）。`0` = 没有在放扑面。
     *
     * 扑面期间窗外**三样东西共用同一个观测距**：中心天体、行星（`SystemSkyFromCruise`）
     * 与轨道线（`SystemOrbitRings`）。旧实现把扑面只做在中心天体真球上、
     * 而行星走显示约定、轨道线走物理投影，三套排布对不上（负责人 2026-11-15 报告）。
     */
    private var arrivalApproachFarAu: Double = 0.0

    /** 抵达扑面：终点观测距（= 到站落点距，AU）。见 [arrivalApproachFarAu]。 */
    private var arrivalApproachNearAu: Double = 0.0

    /** 抵达扑面已走过的秒数；`null` = 不在扑面。 */
    private var arrivalApproachElapsedSeconds: Float? = null

    /**
     * 扑面期间已经画到第几格轨道线（进度 1/12 一格）。
     *
     * 一条轨道线重建一次实测 79–95 ms（BUG-0065 的 `replaceWithMeshModel`），
     * 5 s × 60 fps 每帧重建会把帧时间打穿。按 12 格节流 ≈ 每 0.42 s 一次，
     * 总开销约 1 s，而"线随行星一起收缩"的观感差别在 5 s 里看不出来。
     */
    private var arrivalApproachRingStep: Int = -1

    /**
     * 已经**撤下窗外内容**的那个行星系 id（`null` = 当前还在系内画着）。
     *
     * 只做"清一次"的锁存：飞出行星系边界之后每帧都清一遍毫无意义（还会刷日志），
     * 而回来的路径（新系统落点 0.05–0.3 AU）离门槛极远，下一帧自然就复位了 ——
     * 所以不需要在每个 `cruiseSystem = system` 的赋值点手动重置。
     */
    private var detachedSystemId: String? = null

    /**
     * 行星轨道线重建账本：上一次烘进网格的是"哪个船位 + 锁了哪颗行星"。
     *
     * 收成一个对象而不是两个字段，是为了让"读旧值 / 写新值"只有一种顺序 ——
     * 分开放在两个字段里，先写后判会把"锁定变了"这件事吃掉（BUG-0023）。
     */
    private val orbitRingRefresh = OrbitRingRefreshGate()

    /**
     * 轨道线的帧序号（只增不减）：每次 [refreshOrbitRings] 自增一次。
     *
     * 用途是 `OrbitRingRefreshGate` 的**帧数下限**（BUG-0065）：超巡时"相对位移"判据
     * 在模拟器的低帧率下恒真，只靠它会每帧重建 13 条线（201–852 ms/次）。
     * 帧序号让重建频率与帧率成正比，而不是反比。
     *
     * 只在 [refreshOrbitRings] 里自增：那是**唯一**会给轨道线记账的入口，
     * 到站预装 / 调试摆位这些 `force` 路径也算一帧（否则它们之后会立刻再重建一次）。
     */
    private var orbitRingFrameIndex = 0L

    /**
     * 本帧画出去的那个逃逸圈轴向（**天球方向**）；`null` = 本帧没有干扰圈。
     *
     * 供调试指令 `face escape` 用：指令必须与**画出来的那个圈**同源，
     * 另算一份（自己做一次基变换）会让船头对准的方向与圈心差几度，
     * 于是"明明对准了圈心、锥内却不亮"。
     */
    private var lastEscapeAxisStageDirection: Vec3? = null

    /**
     * 运行时调试指令队列：网络线程投递、帧循环执行（见 `debug/command`）。
     *
     * 之所以要排队而不是在 HTTP 线程直接执行：飞行状态与场景实体都是单写者，
     * 跨线程写会与帧循环并发改同一份状态。
     */
    private val debugCommandInbox = DebugCommandInbox()

    /** 局域网调试通道；`null` = 未启动（release 包 / 端口被占用）。 */
    private var debugCommandServer: DebugCommandServer? = null

    /**
     * `debugCommandServer` 绑定连续失败的次数（只用于"重试 + 限流打日志"）。
     *
     * 为什么需要：宿主在 Stage 往返里创建，旧 Stage 的监听套接字可能还没释放 ⇒ 首次
     * `start()` 失败。只试一次的后果是通道永久死掉（BUG-0187）；每帧都打日志则会冲掉
     * 其它日志（BUG-0183 的形态），所以按 1/2/3 与每 300 次打一行。
     */
    private var debugServerBindFailures: Int = 0

    /**
     * 「下一帧把眼位报成不可信」的一次性标记（`render trust drop`，**调试用**）。
     *
     * 为什么要有：模拟器头姿一直有效，造不出"单帧丢失"，而"分级停用 → 防抖恢复"
     * 是 E3 唯一需要人工注入才能验的路径。消费即清（见 [activityPoseSample]），
     * 所以它只影响一帧，正好复现真机上要防的那种毛刺。
     */
    private var dropEyeTrustOnce = false

    /**
     * 容器的导航句柄（`LocalSpatialNavigator`），`panel hide/show` 用它收起 / 恢复默认窗口。
     *
     * 由 `UniverseStage` 在组合好之后注入（本类拿不到 Compose 的 CompositionLocal）。
     * `null` = Stage 还没组合完，或本包没有可导航的容器；此时指令返回一句可读的失败原因，
     * 不抛异常 —— 调试通道起不来不该拖死帧循环。
     */
    private var windowNavigator: SpatialNavigator? = null

    /**
     * 平板背板是否已被"收到视野外"（`tablet hide`）。
     *
     * 只用于状态回显与"收起后不要被帧循环重新摆回来"：
     * 背板实体始终存在（见 [SetTabletVisible][com.spacetraveler.debug.command.DebugCommand.SetTabletVisible] 的注释）。
     */
    private var tabletParked: Boolean = false

    /**
     * 表面接触锁存：飞船正贴在某个天体间隙内（每帧压住前进速度）。
     *
     * 有它才能把「撞停」做成状态而不是一次性动作 —— `FlightDynamics.step` 每帧都按
     * 杆位重新加速，单次归零下一帧就恢复原速。同时让 `SURFACE-GATE` 只在进入 /
     * 离开接触时各打一行日志，不会每帧刷屏。
     */
    private var surfaceContactLatched: Boolean = false

    /**
     * 上一次「安全壳刷回」日志的时刻（`System.nanoTime`，纳秒）；`0` = 还没打过。
     *
     * 只给无高度场天体（黑洞）的钳位读数用。它是**逐帧**成立的判据，没有"接触锁存"
     * 可依靠（船可以贴着壳面飞），所以用时间节流（1 s）。
     */
    private var shellSnapLogNanos: Long = 0L

    /**
     * 本帧生效的**表面接触模式**（飞行 / 降落）。
     *
     * 2026-11-19 产品口径：飞行模式贴到 **100 m** 就重置回 100 m、不锁存、可以继续飞；
     * 降落模式才固定在地面 5 m 且锁存后不能移动。
     *
     * 2026-11-19 第 3 条起它**可变**：玩家在驾驶台按「降落」→ [requestLanding] 切成
     * [SurfaceContactMode.LANDING]，落到 5 m 并锁存；起飞（背对天体 + 杆位过线）或
     * 中途取消（[cancelLanding]）切回 [SurfaceContactMode.FLIGHT]。
     *
     * 切换只允许发生在这三个入口里（组合根选模式），**不要**在帧循环里按条件随手指派 ——
     * 那会让"贴到 5 m 是重置还是锁存"变成不可预测的状态。
     */
    private var surfaceMode: SurfaceContactMode = SurfaceContactMode.FLIGHT

    /** 全息地形盘（悬在座舱里那块圆盘）；场景重建时重新挂。 */
    private var landingHologram: LandingHologram? = null

    /** 最近一次降落评估（按 [LANDING_ASSESS_INTERVAL_NANOS] 刷新）；`null` = 下方没有地形。 */
    private var landingReading: LandingSite.Reading? = null

    /** [landingReading] 对应的天体名（界面与日志用）。 */
    private var landingBodyLabel: String? = null

    /**
     * [landingReading] 对应天体的**登陆类别**（`LandingPermission` 的输入）。
     *
     * 与 [landingBodyLabel] 同生命周期：评估产生时一起写、评估失效时一起置空。
     * 有了它，[requestLandingInternal] 才能在**同一个入口**上给出
     * `BODY_NOT_PERMITTED`，而不必在按钮 / 调试指令 / 航线三处各判一次。
     */
    private var landingBodyClass: LandingBodyClass? = null

    /**
     * 最近一次"登陆许可闸"打日志用的键；值不变就不重复打。
     *
     * 闸门在逐帧路径上，每帧打一行会把 logcat 刷满（贴着一颗气巨飞就是每秒 60 行）。
     */
    private var landingPermissionLogKey: String? = null

    /**
     * **地表接近控制器**（纯逻辑）：阶段、目标高度、扫描与起飞都由它决定。
     *
     * 组合根只做两件事：把本帧读数（离地高度 / 倾角 / 脚下判定）喂进去，
     * 把返回的 [SurfaceCommand] 落成船位。这样"什么时候算摆平、扫描多久算失败、
     * 5 m 与 100 m 的到位判据"全部可以在 JVM 里验（见 `SurfaceApproachTest`）。
     */
    private val surfaceApproach = SurfaceApproach()

    /**
     * 当前航线执行器；`null` = 没有在跑航线。
     *
     * 它只持有游标与阶段（纯逻辑），并**只通过 [ShipOperations] 发意图**：
     * 不摆位、不改船位。导航 / 降落 / 起飞的落地由本类实现的那份消费者负责，
     * 见 [hostShipOperations]。这样"停靠后要不要起飞""产品拒绝降落怎么办"
     * 可以直接在 JVM 里验（`RouteDirectorTest`），不需要模拟器、不需要 SDK。
     */
    private var routeDirector: RouteDirector? = null

    /**
     * 是否正在进行地表接近（自动降落 / 摆平 / 扫描 / 停靠 / 起飞）。
     *
     * 只读：写入口是 [surfaceApproach] 的 `begin` / `cancel` / `beginTakeoff`。
     * 以前它是一个裸 `Boolean`，与控制器各存一份状态，现在合成一份。
     */
    private val landingDescentActive: Boolean get() = surfaceApproach.isActive

    /**
     * 读数用的「下降中」：只表示**正在向下移动**的阶段（[SurfacePhase.APPROACH] / [SurfacePhase.DESCENT]）。
     *
     * [landingDescentActive] 的口径是"阶段 ≠ IDLE"，含 `DOCKED`（已经停在 5 m）与 `TAKEOFF`（正在升空）。
     * 拿它当"下降中"会让读数自相矛盾：2026-11-27 实测 `阶段=DOCKED 下降中=true`、
     * `阶段=TAKEOFF 下降中=true`。逻辑侧仍然用 [landingDescentActive]（判"在流程里"），
     * **读数**必须与阶段同名同义。
     */
    private val landingDescendingNow: Boolean
        get() = surfaceApproach.phase == SurfacePhase.APPROACH ||
            surfaceApproach.phase == SurfacePhase.DESCENT

    /** 自动下降的目标：天体中心（AU，双精度）。 */
    private var landingTargetCenterAu: DoubleVec3? = null

    /** 自动下降的目标：该天体的解析高度场。 */
    private var landingTargetTerrain: TerrainHeightField? = null

    /** 自动下降的目标：平均球面半径（米）。 */
    private var landingTargetSurfaceRadiusM: Double = 0.0

    /**
     * 产品层主动放弃接近时给出的原因，等航线执行器下一帧取走。
     *
     * 为什么需要中转：`SurfaceApproach` 的扫描超时会在 [advanceSurfaceApproach] 里
     * 直接取消接近，等到 [advanceRoute] 看遥测时阶段已经是 `IDLE`，产品给的原因
     * （`SCAN_TIMEOUT`）就丢了，只能记成笼统的"接近被取消"（审查 #14）。
     * 唯一写者：[advanceSurfaceApproach]；唯一读清者：[advanceRoute]。
     */
    private var pendingApproachAbortReason: RouteSkipReason? = null

    /** 上一次做降落评估的时刻（纳秒）：5 Hz 足够，坡面不会一帧一变。 */
    private var landingAssessNanos: Long = 0L

    /**
     * 上一次评估对应的天体中心（AU，双精度）。
     *
     * 换天体时必须立刻重算（不能等节流窗口）：船从行星飞到卫星上时，
     * 沿用行星的读数会让盘面和按钮在最多 200 ms 里描述另一颗星的地面。
     * `null` = 上一次评估时下方没有可降落的陆地。
     */
    private var landingAssessCenterAu: DoubleVec3? = null

    /** 上一次打日志的判定键：只在"能不能降落 / 为什么不能"变化时打一行。 */
    private var landingVerdictLogKey: String? = null

    /**
     * **着陆锁存**：飞船已经停在 [SurfaceContactMode.LANDING] 的 5 m 悬停上，直到玩家
     * "背对天体 + 杆位过起飞线"才解除。
     *
     * 与 [surfaceContactLatched] 分开的原因：那个只表示"本帧检测到接触"（刷回的动作是径向的，
     * 切向飞出间隙的那一帧就不算接触），而这一份表示"船确实停在表面不动" ——
     * 它是"降落看风景"能停住的那把锁（见 [LandingHold]）。
     *
     * **飞行模式不会置它**（[SurfaceContactMode.FLIGHT.latchesOnFloor] = false）：
     * 飞行中贴地只重置高度，不锁存。
     */
    private var landedLatched: Boolean = false

    /** 着陆锁存对应的天体名（起飞 / 着陆日志用）；`null` = 没有在着陆。 */
    private var landedBodyLabel: String? = null

    /**
     * **待恢复的停靠状态**（`P4-D6d-2` / 审查 S4）：存档说这个船位是停靠落点，
     * 但此刻还没有喂过一帧降落评估，[landingTargetCenterAu] 等目标量仍是空的。
     *
     * 为什么不能在建会话时就把控制器推到 `DOCKED`：帧循环的顺序是
     * `advanceSurfaceApproach`（要用目标天体）→ `updateLandingAssessment`（产出目标天体），
     * 第一帧推进时目标还是 `null`，[advanceSurfaceApproach] 会判"地形不可用"并取消接近，
     * 于是恢复一帧就被自己撤回。
     *
     * 写法：本帧评估把目标填上之后，同一帧末尾再推到 `DOCKED`；下一帧起就与
     * "正常降落到位"完全同一条路径。
     */
    private var restoreDockedPending: Boolean = false

    /** 待恢复停靠已经等了多少秒；超 [RESTORE_DOCKED_TIMEOUT_SECONDS] 就降级成飞行模式。 */
    private var restoreDockedElapsedSeconds: Float = 0f

    /**
     * 本帧**物理半角最大**（也就是压在脸上）的那颗天体的名字；`null` = 本帧没有天体。
     *
     * 用途有两处，语义不同，别混：
     *
     * - **HUD「天体」行**：只在它真的"贴近"时报（进了曲壳带或干扰范围），见 [hudExtrasOf]；
     * - **`SURFACE-GATE` 日志**：撞停那一帧读它，说清"贴的是哪颗"，
     *   否则多颗天体同时在近处时分不清是行星还是主星触发的撞停。
     *
     * 以前只在撞停时写，于是贴着月面（半角 80°、窗外全是地表）时 HUD 仍报
     * 「视野内没有贴近的天体」—— BUG-0064。
     */
    private var contactBodyLabel: String? = null

    /**
     * [contactBodyLabel] 那颗天体的**离地高度**（米，可为负 = 已在地形内部）。
     *
     * 岩质走解析高度场的扫掠最小值（与撞停判据同一个数），其余走平均球面。
     */
    private var contactAltitudeM: Double = 0.0

    /**
     * 本帧最近那个天体的**物理半角**（度，`asin(R/d)`）。
     *
     * 面板「天体」那行的次读数用它：玩家想知道的是"它在我视野里有多大"，
     * 而离地高度对大小天体不能横向比较（同样 1000 km，恒星几乎没有张角）。
     */
    private var contactHalfAngleDegrees: Float = 0f

    /**
     * 贴地取证的**当地太阳高度角覆盖**（度）：`null` = 按真实几何。
     *
     * 语义：把主星方向的**仰角**换成这个值，方位角保持不变（见 [SurfaceSunPhase]）。
     * 粘性：设了之后一直生效，`land` / `planet` 重新摆位也不会清 —— 取证时要反复改高度与
     * 视角，每次都得重发相位会让人漏掉。`sun phase auto` 清回真实几何。
     */
    private var landingSunPhaseDeg: Double? = null

    /**
     * `sun phase` 覆盖仰角时用的**当地天顶**（天体固定系单位方向，见 [SurfaceSunPhase]）。
     *
     * 缺省 `(0,0,−1)` = 旧落点（0°N 180°E）的天顶。`land ... <纬度> <经度>` 摆位时改成
     * 那个子点的外法线：写死不动的旧常量在撒哈拉上会把"太阳 30°"算成"太阳 −18°"
     * （2026-11-20 实测 `太阳·地法线 = −0.31`，要求 +0.50），取证画面整窗发黑。
     * `sun phase` 本身粘性，所以这个天顶也必须跟着落点更新，而不是只在指令里设一次。
     */
    private var landingSunZenithBody: DoubleVec3 = DoubleVec3(0.0, 0.0, -1.0)

    /**
     * 当前生效的地形**生成途径**标识（`relief` 指令可改；初值 = 编译期 [DEBUG_TERRAIN_RELIEF]）。
     *
     * 为什么要能在运行时改：[DEBUG_TERRAIN_RELIEF] 是常量，换一次途径要重装一次包，
     * 而"多条途径做交叉对比"要求同机位 / 同太阳高度 / 同云量下只变途径这一个变量。
     * 只有 [DEBUG_TERRAIN_RELIEF_BODIES] 里的天体读它，其余天体恒走程序化。
     */
    private var activeTerrainReliefId: String = DEBUG_TERRAIN_RELIEF

    /**
     * 最近一次 `land` 摆位的入参；`null` = 本会话还没贴地摆过位。
     *
     * 用途唯一：换地形生成途径之后**用同一组参数重摆一次**。不重摆的话船仍在"按旧途径
     * 算出来的地面上方 N 米"，而新途径在那一点的地形可能高出/低出几公里 ——
     * 2026-11-20 实测切到 `procedural` 后同一落点离地变成 2 360 m，T3 视距判据
     * （上限 87 m）当场退回 T2，A/B 两帧一个是 T3 真几何、一个是 T2 曲壳带，比的是渲染器不是途径。
     *
     * @property altitudeM `land` 的第一个参数（离地高度，米）
     * @property planetIndex 行星下标；`null` = 地球
     * @property latitudeDeg 纬度（度）；`null` = 默认落点
     * @property longitudeDeg 经度（度）；`null` = 默认落点
     */
    private data class LandRequest(
        val altitudeM: Double,
        val planetIndex: Int?,
        val latitudeDeg: Double?,
        val longitudeDeg: Double?,
    )

    /** 上一次 `land` 的入参（见 [LandRequest] 为什么需要它）。 */
    private var lastLandRequest: LandRequest? = null

    /**
     * `face window` 待校验的对准（天体 label + 目标窗外法线 + 写入前的旋转），下一批帧消费。
     *
     * 为什么要带"写入前的旋转"：`face window` 写的是飞船姿态，天球层要到**之后某一帧**才按
     * 新姿态摆过；只等一帧会读到旧旋转，量出来的是**写入前**的夹角（实测把 0.02° 读成 31°）。
     * 所以这里等"生效旋转真的换掉"再量，并给一个帧数上限兜底（等不到就明说没生效）。
     */
    private var pendingFaceCheck: PendingFaceCheck? = null

    /**
     * 一次待校验的对准。
     *
     * @property label 对准的天体 label（与 `SkyBody.label` 同一套）
     * @property outward 目标窗外法线（Stage 单位向量）
     * @property rotationBeforeWrite 写姿态那一刻的生效天球旋转（用它判"已经换过来了"）
     * @property framesLeft 还能等几帧；归零仍没换过来就打"未生效"
     */
    private data class PendingFaceCheck(
        val label: String,
        val outward: Vec3,
        val rotationBeforeWrite: FlightQuat,
        var framesLeft: Int,
    )

    /**
     * 本帧 T2 曲壳带的**判据读数**（`surface gpu status` 的尾巴）。
     *
     * 记录"窗口该不该画地表"的三个输入 —— 物理半角 / 眼距 / 有没有 GPU 参数 ——
     * 因为"窗外什么都没有"既可能是没进带、也可能是进了带但贴图没建好，
     * 两者在日志里长得一样（本项排查踩到）。
     */
    private var surfaceBandReadout: String? = null

    /**
     * 岩质行星的解析高度场缓存（按行星名）。
     *
     * ## 为什么必须缓存
     *
     * `TerrainHeightField.forBody` 每次会派生 3 个种子并构造对象；近域每帧对每颗行星
     * 调一次就是每帧十几次分配。更关键的是**碰撞与着色必须是同一个地形**：
     * T2 着色器走 `PlanetSurfaceView.painter`（内部 `forBody`），
     * 若这里每帧新建一个实例，只要振幅或种子的派生方式有一丁点不同，
     * 就会"撞在一座看不见的山上"。同名字 → 同实例 → 结论可复现。
     *
     * 生命周期：随 `cruiseSystem` 一起清空（见 `clearCruiseSystem` 一类的收尾处）。
     */
    private val terrainFieldsByPlanetName = mutableMapOf<String, TerrainHeightField>()

    /**
     * 中心天体的解析高度场缓存（`P2-B7`）：每个行星系只有一份**平坦伪高度场**。
     *
     * 键是 `"flat/<行星系 id>"`：种子按 `"<行星系 id>/center"` 派生，
     * 换系即换键，不会把上一颗恒星的高度场带过去。
     * 恒星 / 中子星 / 白矮星共用同一形态（只差半径），所以不需要按类型分开缓存。
     */
    private val centerTerrainFieldsBySystem = mutableMapOf<String, TerrainHeightField>()

    /**
     * T2 曲壳带的接管判定（进入阈值 + 锁定 + 回滞退出）。
     *
     * 与 `SurfaceBandSelector` 同样只由渲染侧单线程读写；不共用那个选择器是因为
     * 它的状态属于"玩家脚下那颗天体"，而这里是"窗外最大那颗"——贴地看一颗行星时，
     * 窗外另一颗远处天体的张角完全可能更大，两者的带不一定是同一条。
     *
     * 阈值在**进带那一刻锁定**：接管阈值取决于眼到窗距离，走动会让它漂移
     * （0.5 m ≈ 3.6°，与 2° 的回滞同量级），不锁就会在临界角上来回硬切（BUG-0071）。
     */
    private val surfaceHandover = SurfaceHandoverLatch()

    /**
     * 上一帧的升档锁状态，用来把「锁上 / 解锁」打成分辨率更高的一行日志。
     *
     * 与 [surfaceContactLatched] 分开：接触锁存说的是"撞停"，这个说的是"能不能加速"，
     * 两者可以不同时发生（例如在 30 万 km 外就已经锁升档，但还没接触）。
     */
    private var upshiftLockLatched: Boolean = false

    /**
     * 上一帧窗外是否画着**天体世界视界线**（`WorldHorizon`）。
     *
     * 只做两件事：一是收线阈值的那点滞回（`WorldHorizon.shouldDrawRing` 的输入），
     * 二是"亮起 / 收起"各打一行日志。**不参与**任何飞行判定。
     */
    private var horizonRingVisible: Boolean = false

    /**
     * 视界限速是否已经打过"进界"那行日志。
     *
     * 限速是每帧夹的（每帧都会真的改状态），但日志只在**第一次真的压下来**时打一行，
     * 否则 60 Hz 会把 logcat 刷满。
     */
    private var horizonSpeedCapLogged: Boolean = false

    /**
     * 上一帧是否处在**逃逸锥**内（背对天体），用来打「进入 / 离开」的日志。
     *
     * 与 [upshiftLockLatched] 分开：锁存是回滞用的，这个是玩家朝向的实时状态。
     */
    private var escapeConeLatched: Boolean = false
    /** 程序化天图绑定失败后允许再试一次的订单键。 */
    private var proceduralSkyRetryKey: String? = null

    /**
     * `galaxy sky` 指令要求落地验收的那张天图的**订单键**；`null` = 没有待导出。
     *
     * 为什么记键而不是星系 id：跟随重烘之后同一颗星系有多张合法天图，
     * 只有键能把"要导出哪一张"说清楚（[GalaxySkyBakeOrder]）。
     */
    private var debugSkyDumpKey: String? = null

    /**
     * 跃迁途中正在显示的远方目标星系占位（impostor）的 id；`null` = 当前没挂。
     *
     * 只用来记"要不要清"和打日志。占位本身是**独立实体**（不顶替团成员层），
     * 角径 / 亮度的逐帧更新由 `PortholeSpace.setVoidGalaxyImpostorLook` 自己节流。
     */
    private var warpApproachImpostorGalaxyId: String? = null

    /** 窗口期已对某个星系发起过提交（避免每帧重复 requestSkySwap）。 */
    private var warpSkyCommitRequestedGalaxyId: String? = null

    /**
     * 当前停靠的**无内部结构**目标（团 / 星系）：id、种类、方向与成员数；`null` = 没有。
     *
     * 与 [FlightSession.dockedStructureId] 分工：
     *
     * | 谁 | 记什么 |
     * | --- | --- |
     * | 会话 | 事实（"我停在哪"），供挡路闸门与日志用 |
     * | 本组字段 | 演出（画什么、从哪开始），随抵达记录一次性写入 |
     *
     * 为什么方向不向会话要：抵达后 `warp.target` 已被清掉（抵达 = 三条解除锁定之一），
     * 而**窗外构图还要它**。在抵达那一刻抄一份是最省事、也最不会漂的做法。
     */
    private var dockedStructureTarget: WarpTarget? = null

    /** 停靠演出已经跑了多少秒（`null` = 没有停靠演出）；驱动 [DockingSweep]。 */
    private var dockedStructureElapsedSeconds: Float? = null

    /**
     * 上一次把停靠构图交给窗外时的包络半角（度）；`-1` = 还没交过（下一帧必须交一次）。
     *
     * **不要**用它当"每帧重算"的判据：`showVoidGalaxies` 会重建整个 mesh（300 多片），
     * 每帧重建就是 BUG-0104 的形状（贴片按亮度重建、实测 9.6 次/秒掉帧）。
     * 只在角径真的变了 [DOCKED_COMPOSITION_STEP_DEG] 才重建。
     */
    private var dockedCompositionHalfAngleDeg: Float = -1f

    /**
     * 停靠结构的**特征半径**（ly）；`0` = 还没算（不是结构 / 已经收尾）。
     *
     * 由 [StructureDockScale] 按目标类别与星表成员数估出来，只服务"角径该多大"这一件事。
     * 与 [dockedStructureDiameterLightYears] 同时写入，分开命名是因为判据用直径、几何用半径。
     */
    private var dockedStructureRadiusLightYears: Double = 0.0

    /** 停靠结构的**特征直径**（ly）；日志与"位移占直径多少"的判据用它。 */
    private var dockedStructureDiameterLightYears: Double = 0.0

    /**
     * 停靠以来沿"船 → 结构中心"的**径向累计位移**（ly，正 = 靠近，负 = 远离）。
     *
     * 逐帧用 `速度 · 指向结构的方向 × dt` 积分，而不是读 `FlightState.positionMeters`：
     * 后者是天球坐标里的累计量，跃迁档下是 1e26 m 量级的 `Float`，两个大数相减会把
     * 亚光速的位移（一分钟几百 km）整个吃掉。这里只累加停靠期间的那一段，量级正确。
     *
     * 单一所有者是本组（演出层）：它只影响**渲染角径**，绝不回写速度 / 距离 / 层级。
     */
    private var dockedRadialTravelLightYears: Double = 0.0

    /**
     * 构图重建的冷却（秒）。
     *
     * 远离速度到跃迁档时角径每秒可变上百度的量级；只靠 [DOCKED_COMPOSITION_STEP_DEG]
     * 会每帧重建一次 400 多片的 mesh（BUG-0104 的形状）。冷却把重建压到最多 4 次/秒；
     * 那个速度下结构本来就在 1 s 内缩成一个点，跳变看不出来。
     */
    private var dockedCompositionCooldownSeconds: Float = 0f

    /** 上一次因几何变化重建构图时，位移占结构直径的**整数百分比**（日志分桶用，防刷屏）。 */
    private var dockedLoggedTravelPercent: Int = -1

    /** 本次停靠是否已经打过"滑行结束"的那一行几何读数（每次停靠只打一次）。 */
    private var dockedSweepSettledLogged: Boolean = false

    /**
     * 挡路闸门的**锁存**状态（回滞用）：上一帧是否已经挡住。
     *
     * 必须在这里而不是在 `StructureApproachGate` 里：纯函数不持有状态，回滞的"上一帧"
     * 是组合根的事（与 `upshiftLockLatched` 同一个写法）。
     */
    private var structureApproachBlockedLatched: Boolean = false

    /** 距离上一次操作面输入日志的秒数（[DEBUG_FLIGHT_INPUT_LOG] 节流用）。 */
    private var inputLogElapsedSeconds: Float = 0f

    /** 距离上一次头姿日志的秒数（[DEBUG_HMD_TRACKING_LOG] 节流用）。 */
    private var hmdLogElapsedSeconds: Float = 0f

    /** 上一次记入日志的输入快照；用于边沿触发（轴值跳变立刻记一行）。 */
    private var lastLoggedInput: FlightInput? = null

    /** 上一次记入日志的推力杆位置；`null` = 还没记过（杆位不在 [FlightInput] 里）。 */
    private var lastLoggedLever: Float? = null

    /** 上一次记入日志的档位；用于只在**迁移那一次**打一行档位日志。 */
    private var lastLoggedTier: ThrottleTier? = null

    /** 上一次记入日志的跃迁相位；只在**变化那一次**打一行（心跳式日志会淹掉自己）。 */
    private var lastLoggedWarpPhase: WarpPhase? = null

    /** 上一次记入日志的跃迁目标 id；用于"锁定 / 清空"各打一行。 */
    private var lastLoggedWarpTargetId: String? = null

    /** 上一次记入日志的自动朝向接管状态；只在接管 / 交回那一次打一行（初值 `false`，免得上电就印一行"交回"）。 */
    private var lastLoggedAutoFacing: Boolean = false

    /**
     * 上一次记入日志的"无目标跃迁档位"；`null` = 上一次不是无目标跃迁。
     *
     * 只在档位变化时打一行 `WARP-TARGET: 无目标跃迁`：跃迁档一帧就跨完，做成心跳会刷屏。
     */
    private var lastLoggedTargetlessTier: ThrottleTier? = null

    /**
     * "升档被拒（无目标）"是否已经报过；`true` 时不再重复打日志。
     *
     * 复位条件见 `logTierTransition`：目标出现、或杆离开越界区 —— 那一轮推杆才算结束。
     */
    private var reportedNoTargetUpshift: Boolean = false

    /**
     * 上一次记入日志的"船头候选"目标 id；候选变化那一次打一行。
     *
     * 导航球不再自动锁定之后，"点了锁定却没反应"最常见的两个原因就是
     * ①视野里确实没有候选 ②候选是被别的东西顶掉的 —— 这行日志是唯一能区分它们的证据。
     */
    private var lastLoggedHeadingCandidateId: String? = null

    /** 距下一次跃迁倒计时日志的累计秒数（只在跃迁途中且有倒计时时消耗）。 */
    private var warpCountdownLogElapsedSeconds: Float = 0f

    /** 是否已经记过"等待目标天体加载"那一行；用于"开始了"只记一次，就绪后复位。 */
    private var lastLoggedAwaitingLoad: Boolean = false

    /**
     * 是否已经记过"速度距离匹配补偿"那一行。
     *
     * 它同时兼任"窗口刚打开"的边沿标记：补偿结束 → 窗口打开，那一刻记一行
     * `WARP-WINDOW-OPEN`。玩家最能感知的两件事（还在等 / 可以退出了）各一行。
     */
    private var lastLoggedAwaitingMatch: Boolean = false

    // ---- 全流程探针（2026-11-25）：阶段 / 闸门 / 画面 / 模型的边沿标记 ----
    //
    // 这些字段只服务 `trace` 通道，**不改任何飞控状态**。命名统一以 `flow` 开头，
    // 便于一眼区分"产品状态"与"日志边沿状态"；它们全都不参与判定。

    /** 全流程卡滞看门狗（阶段 → 正常上限），只写 `FLOW … step=STALL`。 */
    private val flowWatchdog = FlowWatchdog()

    /** 上一次已上报的降落阶段；只在进入新阶段那一帧写 `FLOW`。 */
    private var lastFlowSurfacePhase: SurfacePhase? = null

    /** 上一次已上报的地表模式；只在切换那一帧写 `STATE`/`FLOW`。 */
    private var lastFlowSurfaceMode: SurfaceContactMode? = null

    /** T2 曲壳带当前是否接管（边沿写 `GATE T2_TAKEOVER` 与 `RENDER`）。 */
    private var flowT2Active: Boolean = false

    /** T3 地形当前归属的天体标签；`null` = 没接管（边沿写 `RENDER`）。 */
    private var flowT3Label: String? = null

    /** 窗外装饰层上一帧是否在画：只在变化时写 `RENDER`，避免每帧刷屏。 */
    private var flowSkyDomeShown: Boolean = false
    private var flowCloudDomeShown: Boolean = false
    private var flowCloudPuffsShown: Boolean = false
    private var flowSunDiskShown: Boolean = false

    /** 已经写过预加载请求的行星系 id（同一趟只写一次 `ARRIVAL_PRELOAD step=REQUEST`）。 */
    private var flowPreloadRequestedSystemId: String? = null

    /** 船头目标检索（预先把 2000 多个天体的方向算好，避免每帧做三角函数）。 */
    private var targetFinder: DeepSkyTargetFinder? = null

    /** 上一次更新 HUD 的时间（纳秒）；用于把 HUD 刷新压到 [HUD_REFRESH_INTERVAL_NANOS]。 */
    private var lastTelemetryNanos: Long = 0L

    /** 自动演示已经跑了多久（秒）；只有 [DEBUG_FLIGHT_AUTOPILOT] 打开时才累加。 */
    private var autopilotElapsedSeconds: Float = 0f

    /**
     * 星体动画累计秒数（单调递增，与飞行状态无关）。
     *
     * 为什么单独一个计时器：它要驱动"恒星自转 / 日珥脉动"，而飞行层在**姿态不变时会
     * 跳过更新**（`SkyFlightRig.apply` 的 `closeEnoughTo` 短路）。挂在飞行状态上
     * 会导致"站着不动时恒星定格"。
     */
    private var starAnimationSeconds: Float = 0f

    /** 档位钻取已经跑了多久（秒）；只有 [DEBUG_TIER_DRILL] 打开时才累加。 */
    private var tierDrillElapsedSeconds: Float = 0f

    /** 档位钻取当前处在时间表第几段；`-1` = 还没开始。 */
    private var tierDrillSegment: Int = -1

    /** 自动演示当前处在时间表第几段；`-1` = 还没开始。 */
    private var autopilotSegment: Int = -1

    /** 面板实体：`initial` 里可能还没登记好，留着重试。 */
    private var panelEntity: Entity? = null

    /** 平板背板是否已挂上（挂过一次就不再重复挂，否则会叠出两块）。 */
    private var tabletAttached = false

    /**
     * 平板背板实体。搬动平板 = 改它的 `TransformComponent`（面板是它的子实体，跟着走）。
     * 挂上之前为 `null`。
     *
     * 类型是 `Entity` 而不是 `ModelEntity`：现役壳体是 `Entity.loadSuspend` 出来的 GLB 实体
     * （`assets/tablet/tablet_shell.glb`），只有降级路径才会是程序化的 `ModelEntity`。
     */
    private var tabletBackplate: Entity? = null

    /**
     * 提前加载好的平板壳体实体（还没挂上时为"待用"）。
     *
     * 为什么要提前：[`loadTabletShellAsync`] 实测在模拟器上要 **971 ms**，同步做会卡住
     * 主线程（面板挂载又必须等它），所以拆成"先在后台加载 → 加载完再挂"。
     */
    private var tabletShell: Entity? = null

    /**
     * 壳体加载结果：`false` = 还在加载，`true` = 已失败（挂盒体兜底）。
     *
     * 与 [tabletShell] 一起表达三态（加载中 / 就绪 / 失败），避免"失败后每次 sync 都重试"。
     */
    private var tabletShellFailed = false

    /** 壳体加载用的作用域：跟着 host 生命周期，`dispose()` 里取消。 */
    private var tabletShellScope: CoroutineScope? = null

    /** 壳体加载任务；非空 = 已经起过（不重复加载）。 */
    private var tabletShellJob: Job? = null

    /** 头姿来源；第一次请求"打开平板终端"时启动，`dispose()` 时停止。 */
    private var headPose: HmdPoseSource? = null

    /**
     * 最近一次采样到的**眼睛位置**（米，Stage 坐标），天球跟眼用。
     *
     * 初值取 `playerEyePositionM()`（站立眼高、Stage 原点）：头姿要几百毫秒才到，
     * 那之前天球也得有个合理的球心，否则开窗瞬间球心在窗上（见 `SkyEyeAnchor`）。
     */
    private var eyePositionM: Vec3 = playerEyePositionM()

    /**
     * 上一次读头姿的时间（纳秒）。读取按 [EYE_SAMPLE_INTERVAL_NANOS] 节流。
     *
     * 为什么不是每帧读：`latestData` 是一次跨进程调用，而天球只需要"走过 1 cm 才动"。
     * 10 Hz 采样 + 1 cm 量化，走动时最多滞后 10 cm，站着不动时一次都不读。
     */
    private var lastEyeSampleNanos = 0L

    /** 天球跟眼的采样次数（日志节流用：首次与每 N 次打一条）。 */
    private var eyeSampleCount = 0

    /**
     * 天空背景切换机（五态：抬盖 → 等资产 → 换 → 揭盖，见 `SkyBackdropTransition`）。
     *
     * 只在**组合根**推进：帧时钟只有 `UniverseStage` 拿得到，切换机不自己起定时器。
     */
    private val skyBackdrop = SkyBackdropTransition()

    /**
     * 跃迁逼近的**模型一侧**（贴脸 3D 星系：底盘 + 6 k 星点）。
     *
     * `null` = 舞台上还没有空间内容（`space` 没建出来）。首次进入逼近窗口时延迟创建：
     * 它要拿 `SpatialViewContent`，而那东西在舞台就绪之前不存在。
     */
    private var warpApproachRig: WarpApproachRig? = null

    /**
     * 上一次打进日志的"本段段表"（目标星系 id + 本段是否会换天），用来避免每帧重复打。
     *
     * 段表按"会不会换天"分两套（BUG-0159），一次跃迁里可能先过一个不换天的团航点、
     * 再过一个换天的星系航点 —— 这两次切换各要留一行，否则事后没法从日志判断
     * "这一段没白闪是段表如此，还是白闪丢了"。
     */
    private var approachStageTableLoggedGalaxyId: String? = null

    /** 与 [approachStageTableLoggedGalaxyId] 配对：那次日志记的是"会换天"还是"过站"。 */
    private var approachStageTableLoggedSkySwap: Boolean = true

    /**
     * 星系**离别**的模型一侧（需求 1b：飞出星系后那颗星系退远、缩成一颗像素）。
     *
     * 与 [warpApproachRig] 分开两件：两个驱动者共用一个实体时，"逼近窗口一关就隐藏"
     * 会顺手把离别的模型也藏掉（可见性双写）。首次离开星系时延迟创建。
     */
    private var galaxyDepartureRig: GalaxyDepartureRig? = null

    /**
     * 星系**底盘**走哪条路：`true` = 片元着色器现画（不烘 32² 贴片）。
     *
     * ## 为什么是组合根唯一开关
     *
     * `gpu-dual-path.mdc` 与 ADR-0022 §3 都要求"两版共用接口、斜切只在组合根"。
     * 三处建 `WarpApproachRig` / `GalaxyDepartureRig` 都把 [galaxyDiskUsesShader] 直接传下去，
     * 其它任何地方都不许再判断一次。
     *
     * ## 探测为什么要做一次真的加载
     *
     * `isAvailable()` 会完整解析节点图（不是"bundle 里有这个文件"）—— 只有这样才能保证
     * "可用性判定过了"就等于"运行时真的能建"。失败时退回 CPU 烘贴片，日志写明退的是什么。
     */
    private val galaxyDiskUsesShader: Boolean by lazy {
        val available = GalaxyDiskShader.isAvailable()
        Log.i(
            "SpaceTraveler",
            if (available) {
                "GALAXY-DISK: 底盘走着色器（盘面现画，不烘贴片）"
            } else {
                "GALAXY-DISK: 底盘退回 CPU 烘贴片（着色器材质不可用，见上一行原因）"
            },
        )
        available
    }

    /**
     * 当前是否处于**跃迁疾驰档**（`tier ≥ JUMP_SECTOR` 且在 TRANSIT、逼近相位不是 PERFORMANCE）。
     *
     * 由 `advanceWarpShear` 每帧算一次、供三处读：窗外剖面（熄天球）、
     * 星尘光束长度、红移色层。缓存在这里是"本帧只算一次"的约定。
     */
    private var warpShearActive = false

    /**
     * 红移 / 蓝移遮罩的**淡入淡出系数**（`0..1`）。
     *
     * ## 为什么需要它（BUG-0105）
     *
     * 旧实现退出疾驰档那一帧直接把色层不透明度写成 0 —— 表现是"降档时红移现象突然消失"。
     * 物理上降档就是**减速**，红移该随速度退，不该一刀切断。现在改成按
     * [WarpRedshiftCurtain.FADE_SECONDS] 线性收，降档 / 退出 / 表演接管共用同一条收尾。
     */
    private var shearCurtainFade = 0f

    /**
     * 遮罩波浪的**累计相位**（弧度，单调递增）。
     *
     * ## 为什么不再存"秒"
     *
     * 2026-11-16 起换档时波速也要渐变（2 s）。旧写法是 `相位 = 秒 × 本帧波速`，
     * 波速一变相位立刻跳（`0.45 → 1.75` 等于相位乘 3.9），边缘形状会闪一下。
     * 现在每帧用**当帧波速**累加弧度，速度过渡期间相位连续。
     */
    private var shearCurtainPhaseRadians = 0f

    /**
     * 这一帧遮罩的**外观**（色相 / 边缘极角 / 破碎 / 波速 / 亮度 / 梭半径）。
     *
     * 组合根每帧用 [WarpRedshiftCurtain.approachTuning] 把它往目标档位的值推，
     * 于是"换档后颜色与边缘拉伸在 2 s 内渐变"是几何与色相一起平滑，不是只淡不换。
     * `null` = 还没建过（第一帧直接取目标值，不做过渡）。
     */
    private var shearCurtainTuning: WarpRedshiftCurtain.Tuning? = null

    /**
     * 本帧遮罩外观的非空读取（[advanceShearCurtainTuning] 在同一帧已经推进过）。
     *
     * 兜底取最低疾驰档：只会在"从未进过疾驰档就有人读它"时命中，那种情况下
     * 遮罩本身是淡出状态，取哪一档都不影响画面，但避免用 `!!` 留一个可崩点。
     */
    private val currentShearCurtainTuning: WarpRedshiftCurtain.Tuning
        get() = shearCurtainTuning ?: WarpRedshiftCurtain.tuningOf(ThrottleTier.JUMP_SECTOR)

    /** 距上一次重建遮罩网格过了多少秒（按 [WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS] 节流）。 */
    private var shearCurtainSinceRebuild = 0f

    /** 遮罩是否已经建过实体（第一次进入疾驰档时建，之后只换网格）。 */
    private var shearCurtainBuilt = false

    /**
     * 遮罩朝向是否**相对航向翻 180°**（`shear curtain flip`，**只给调试用**）。
     *
     * ## 它解决什么
     *
     * 前蓝 / 后红是按航向分的，而舷窗固定在房间里；飞船转向时整片星空跟着转，
     * 所以模拟器这间房**唯一那扇窗永远朝着航向看**，船尾那片红幕没有窗口能看见。
     * 翻 180° 后同一扇窗就能核对红幕（色表、`(1−t²)` 淡出、边缘破碎）。
     *
     * 默认 `false`；产品路径不会写它，只有调试指令会。
     */
    private var shearCurtainFlipped = false

    /**
     * 只给**水幕**用的档位覆盖（`shear tier <档位名>`，**只给调试用**）。
     *
     * ## 为什么不能用真实档位
     *
     * 跃迁途中档位由速度带推出来：实测强制写 `tier jump_observable` 之后，**下一次状态回读
     * 已经退回 `jump_intergalactic`**。于是"档越高、边缘越破碎、波浪越快"这条观感
     * 在模拟器上没法停在两档上 A/B。
     *
     * 这里只覆盖 `WarpRedshiftCurtain.build(tier = ...)` 的入参，不动飞行状态。
     * `null` = 用 `session.tier()`（产品行为）。
     */
    private var shearCurtainTierOverride: ThrottleTier? = null

    /**
     * 疾驰档那段"船尾星系后掠"用的是哪个星系；`null` = 没在放（或已放完）。
     *
     * 与真实离别共用 [galaxyDepartureRig]，差别只在**方向（船尾）与速度（×5）**。
     */
    private var shearDepartureGalaxyId: String? = null

    /**
     * 上一次看到的所在星系（`WarpLocation.galaxyId` 的上一帧值）。
     *
     * 离别判据是"它从**非空变 null**"：空中退出 / 落到团内虚空会这样，
     * 而 `A → B`（直接跃到另一个星系）不是离别 —— 那一趟由逼近表演负责。
     */
    private var lastSeenGalaxyId: String? = null

    /**
     * `galaxy leave` 演示要离别的星系 id；`null` = 没有演示在跑。
     *
     * 只给模拟器取证用（真实离别要先飞进星系再跃出去，而空间面板在模拟器上拖不动，KB C13）。
     */
    private var departureDemoGalaxyId: String? = null

    /** 离别演示的时钟倍率：`1` = 真实 5 s，`0.5` = 放慢一倍便于逐帧截图。 */
    private var departureDemoSpeed: Double = 1.0

    /**
     * 「盘外边界」的位置积分器（需求 1b 的产品触发条件之一）。
     *
     * 与天球跟随的 `SkyFollow` **分开一个实例**，理由是职责不同：跟随只在程序化档跑
     * （母星系档窗外是离线全景，还没有网格），而"离开星系"对每一颗星系都要判。
     * 数学是同一个 `GalacticOdometry`，基线也同一条（进入点半径 8.15 kpc、里程取累计值）。
     *
     * 只在**不在跃迁途中**时累加里程：跃迁是"跳过一段路"，不该因为一次长距离跃迁
     * 就把飞船算到盘外；要离开得靠"一直往外飞"。
     */
    private val galaxyBoundaryOdometry = GalacticOdometry()

    /** 边界积分器的里程基线（光年）：与 `SkyFollow` 同一条尺子（会话累计里程）。 */
    private var lastBoundaryOdometerLightYears = 0.0

    /**
     * 逼近白闪当前的不透明度（第 ⑤⑥ 段，0 = 不闪）。
     *
     * 与 [skyBackdrop] 的闪光壳**共用同一层壳**（`setSkyCoverOpacity`）：
     * 两个来源各写自己的值，写入时取较大者，谁都不会把对方盖掉或被对方盖掉。
     */
    private var approachFlashCover: Float = 0f

    /** 背景切换机本帧的不透明度（与 [approachFlashCover] 取 max 后写给闪光壳）。 */
    private var skyBackdropCoverOpacity: Float = 0f

    /**
     * `galaxy approach` 演示要贴脸的星系 id；`null` = 没有演示在跑。
     *
     * 只给模拟器取证用（真实逼近在模拟器上走不通：空间面板拖不动，KB C13）。
     * 有值时 [advanceWarpApproach] 改用墙钟，而不是 [FlightSession] 的跃迁窗口。
     */
    private var debugApproachGalaxyId: String? = null

    /** 演示时钟倍率：`1` = 真实 10 s 走完六段，`0.5` = 放慢一倍便于逐段截图。 */    private var debugApproachSpeed: Double = 1.0

    /** 演示开始时刻（`System.nanoTime()`，纳秒）；`0` = 没有演示在跑。 */
    private var debugApproachStartedNanos: Long = 0L

    /**
     * 待执行的切换动作；`null` = 当前没有切换在进行。
     *
     * 值本身也是"资产已就绪"的信号：调用方只在**解码完成之后**才请求切换
     * （贴图要先注册成 GPU 资源，见 `UniverseStage` 的画质切换），所以
     * `assetsReady` 恒为 `true`；将来若引入"边解码边抬盖"，在这里换成真实判据即可。
     */
    private var pendingSkySwap: PendingSkySwap? = null

    /** 背景切换的累计次数（日志用：每次切换都值得留一条，切换是低频事件）。 */
    private var skySwapCount = 0

    /** [DEBUG_SKY_BACKDROP_DEMO] 已累计的秒数。 */
    private var skySwapDemoElapsedSeconds = 0f

    /**
     * [DEBUG_SKY_BACKDROP_DEMO] 是否已经发起过（只发起一次）。
     */
    private var skySwapDemoDone = false

    /**
     * [DEBUG_APPROACH_DEMO] 的状态机阶段（见 `runApproachDemo` 的常量）。
     */
    private var approachDemoPhase = APPROACH_DEMO_WAIT

    /** [DEBUG_APPROACH_DEMO] 从开场算起的秒数。 */
    private var approachDemoElapsedSeconds = 0f

    /** 远点保持到这一刻（秒）；到时才开始抵近。 */
    private var approachDemoHoldUntilSeconds = 0f

    /** 下一行读数的时刻（秒）。 */
    private var approachDemoNextLogSeconds = 0f

    /**
     * 一次已受理、尚未执行的背景切换。
     *
     * 为什么需要两个回调：动作（[apply]）在盖满那一帧跑，但**切换可能根本不会执行**
     * （舞台在 0.3 s 窗口内被拆掉、或等资产超时）。那时调用方已经解码好一张
     * 33–134 MB 的贴图，没有任何人会再用它 —— 必须有人关，否则池子一直被占（KB C30）。
     *
     * @param apply 盖满时执行的动作
     * @param onAbandoned 不执行时的清理；`null` = 没有需要收拾的资产
     */
    private class PendingSkySwap(
        val apply: () -> Unit,
        val onAbandoned: (() -> Unit)?,
    )

    /** 上一帧是否处在切换中（用来在回到 Idle 的那一帧打一条结束日志）。 */
    private var skyBackdropWasBusy = false

    /** 是否还有一次"把平板搬到玩家附近"没落地（头姿没到 / 背板还没挂上）。 */
    private var tabletRefreshPending = false

    /**
     * 本次会话是否已经读过"上次放置位置"。
     *
     * 只读一次：玩家第一次看到平板时沿用上次的位置；之后每次点"打开平板终端"
     * 都按"眼前右侧 45°"重新摆（否则召唤按钮看起来没反应）。
     */
    private var tabletPoseRestoredOnce = false

    /**
     * 本次会话是否已经"自动收起 2D 首页面板"。
     *
     * 收起只是一次动作（平台没有"位置"可设），所以只做一次；之后玩家可以用
     * `panel show` 或平板上的「首页面板」开关恢复，不会被反复抢走。
     */
    private var homePanelAutoCollapsed = false

    /** 玩家点过"打开平板终端"、但背板当时还没挂上：挂上后要补放一次。 */
    private var tabletTerminalRequested = false

    /** 背板缺失的告警是否已经打过（帧循环里每帧都会重试，不能每帧打一行）。 */
    private var tabletMissingLogged = false

    /** 注册进 [TabletTerminalLink] 的处理器；必须是稳定引用，注销时才能对上。 */
    private val tabletTerminalHandler: () -> Unit = { showTabletTerminal() }

    /** 已经为**哪一份**房间数据建过场景（扫描序号，避免同一份数据重建两次）。 */
    private var appliedScanToken: Int = -1

    /**
     * 在 `attachments` 作用域里登记平板面板。
     *
     * 每帧重组都调一次是**正确行为**（平台按 key 覆盖旧面板）；
     * 这里不要加"只登记一次"的保护。
     */
    fun registerPanel(builder: AttachmentPanelBuilder) {
        builder.registerSettingsTablet(this)
        // 桌侧星图控制面板：与设置平板同在 attachments 作用域里登记，
        // 实体由 `starMapHost.bindPanel` 挂到圆柱桌旁的背板上（见 `StarMapPanelRegistration`）。
        // 语言写进 host 的 state（面板不在平板 Compose 树里，注入 CompositionLocal 传不进去）。
        starMapHost.updatePanelTexts(readoutTextsOf(languageSettings.language))
        builder.registerStarMapPanel(starMapHost)
    }

    /**
     * 把"打开平板终端"的处理器接到跨容器通道上（`Stage` 组合好之后调用一次）。
     *
     * 与 [dispose] 成对：`dispose` 里注销。用固定字段 [tabletTerminalHandler] 而不是
     * 每次新建 lambda，注销时才能用引用比较认出自己。
     */
    fun registerTabletTerminal() {
        TabletTerminalLink.register(tabletTerminalHandler)
    }

    /**
     * 注入容器的导航句柄（`UniverseStage` 组合好之后调用）。
     *
     * 只用于调试通道的 `panel hide/show`：收起默认窗口容器那张 2D 首页面板，
     * 好让 `screencap` 只留下 Stage 的 3D 内容（面板悬在正前方会把窗内观感挡掉）。
     *
     * 幂等：重复注入只是替换引用（平台换了 navigator 实例时正好跟上）。
     *
     * @param navigator 平台给的容器导航句柄
     */
    fun attachWindowNavigator(navigator: SpatialNavigator) {
        windowNavigator = navigator
        // 中间 45° 视野必须清空（需求 5b）。三件装置里只有这一件**不是我们的实体**：
        // 平台文档明确写 "The default WindowContainer does not support configuring its
        // position when opened"（KB：spatial-sdk_..._declare-a-windowcontainer.md），
        // 所以只能收起。收起是可逆的（`restoreWindowContainer`），平板端有开关。
        if (!homePanelAutoCollapsed) {
            homePanelAutoCollapsed = true
            val result = setHomePanelVisible(false)
            Log.i(TAG_EDITOR_HOST, "CABIN-LAYOUT: 进入 Stage 自动收起 2D 首页面板（$result）")
        }
    }

    /**
     * 请求出舱：把本帧的 [lastSurfaceHandover] 交给 [EgressHandoverLatch] 并触发切 Stage。
     *
     * 顺序是硬要求（`docs/design/surface-world.md` §2.3）：
     * 1. **先** publish 到进程内闩（Stage 销毁会一并毁掉本宿主与 Compose 状态）；
     * 2. **再** 调 [onEgressRequested]（组合根执行 `closeStage()` → `openStage(Full)`）。
     * 反序会在切换途中读不到交接单。
     *
     * @param reason 回执里记录的来源（调试指令名 / 未来交互入口），只用于日志。
     * @return true = 已交接并发出切换请求；false = 不在贴地带或界面未就绪。
     */
    fun requestEgressToSurface(reason: String): Boolean {
        val handover = lastSurfaceHandover
        if (handover == null) {
            Log.i(TAG_EDITOR_HOST, "EGRESS: 拒绝（reason=$reason）—— 尚未进入 T3 贴地带")
            return false
        }
        if (!handover.isSelfConsistent()) {
            Log.w(TAG_EDITOR_HOST, "EGRESS: 拒绝（reason=$reason）—— 交接单自检失败 ${handover.bodyLabel}")
            return false
        }
        val trigger = onEgressRequested
        if (trigger == null) {
            Log.i(TAG_EDITOR_HOST, "EGRESS: 拒绝（reason=$reason）—— Stage 导航未就绪")
            return false
        }
        // 出舱前**同步**写一次存档（`P4-D6d-2`）：回舱会重建本类并读这份存档恢复停靠态，
        // 而定时写盘是每 `FLIGHT_SAVE_INTERVAL_SECONDS` 一次 —— 刚落地就出舱会读到
        // "下降途中"的旧存档（`docked=0`），回舱后船会被 100 m 地板顶到天上。
        // 与定时写盘走**同一个** `writeFlightSave`，不新增第二个写者。
        val sessionNow = flight
        if (sessionNow != null) {
            writeFlightSave(sessionNow, WarpAddress.of(sessionNow.location), reason = "出舱")
        } else {
            Log.w(TAG_EDITOR_HOST, "EGRESS: 没有飞行会话，停靠状态未落盘（回舱后会按飞行态恢复）")
        }
        val token = EgressHandoverLatch.publish(handover)
        Log.i(
            TAG_EDITOR_HOST,
            "EGRESS: 已交接 token=$token body=${handover.bodyLabel} " +
                "ground=${handover.groundHeightM} rig=${terrainSurfaceRig?.describe() ?: "n/a"}",
        )
        // 过渡期先收掉圆盘：遮罩是加法光壳，门留在里面会变成"光亮的地板上一块更亮的圆"
        egressPortalRig?.hide()
        trigger()
        return true
    }

    /**
     * 建舱内传送门圆盘（幂等，只在第一次 [sync] 时真的建）。
     *
     * 建失败只是"没有门"：不抛、不拦任何流程（P1 的模拟路径不依赖这层表现）。
     */
    private fun ensureEgressPortal(content: SpatialViewContent) {
        if (egressPortalRig != null) return
        egressPortalRig = EgressPortalRig.create(content)
        if (egressPortalRig == null) {
            Log.w(TAG_EDITOR_HOST, "PORTAL: 圆盘未建成（本场景没有传送门实体，出舱仍可走调试口令）")
            return
        }
        // 建好之后立刻尝试摆一次：房间数据可能先到（`scanToken > 0`），
        // 否则等帧循环在拿到地板后摆。
        egressPortalPlacedScanToken = -1
    }

    /**
     * 每帧推进传送门：**先摆（需要时）→ 再算可用性 → 再写外观**。
     *
     * ## 三条输入分别从哪来
     *
     * | 输入 | 来源 | 为什么不是别的 |
     * | --- | --- | --- |
     * | 地板 | `scan.admittedHorizontal(FLOOR)` | 走准入规则，桌面 / 床面被误标成 `FLOOR` 时不会把门摆到桌面上 |
     * | 朝向 | `currentViewerPose().forward` | 与平板 / HUD 同一个采样；头姿没到时它会退回 Stage −Z，门摆在正前方而不是零向量 |
     * | 停靠 | `surfaceApproach.isDocked` | 与存档 `docked` 同一个判据（`FlightSave` 写的就是它），不另立口径 |
     *
     * ## 为什么摆放不是每帧
     *
     * 每帧按"玩家正前方 1.2 m"重摆会让圆盘跟着人走 —— 那就不是可摆放的门，而是脚底光标。
     * 只在三种事件上重摆：**首次建成 / 换了一份房间数据 / 未停靠→停靠**。
     */
    private fun advanceEgressPortal() {
        val rig = egressPortalRig ?: return
        val nowNanos = System.nanoTime()
        val docked = surfaceApproach.isDocked
        val needPlace =
            rig.spot == null ||
                egressPortalPlacedScanToken != scanToken ||
                (docked && !egressPortalPlacedWhileDocked)
        if (needPlace) {
            placeEgressPortal(rig, docked, nowNanos)
        }
        rig.tick(nowNanos, currentEgressAvailability(docked))
    }

    /**
     * 摆一次圆盘；没有可用地板时只记一行日志（每个 `scanToken` 只记一次）。
     *
     * @param docked 本次摆放时是否已停靠（用于去重"未停靠→停靠"这一次事件）
     */
    private fun placeEgressPortal(rig: EgressPortalRig, docked: Boolean, nowNanos: Long) {
        val floor = scan?.admittedHorizontal(HorizontalKind.FLOOR)
        if (floor == null) {
            if (egressPortalNoFloorLoggedScanToken != scanToken) {
                egressPortalNoFloorLoggedScanToken = scanToken
                Log.i(
                    TAG_EDITOR_HOST,
                    "PORTAL: 还没有可用地板（房间数据=${if (scan == null) "未到" else "无准入地板"}）→ 圆盘暂不摆放",
                )
            }
            return
        }
        val viewer = currentViewerPose()
        val spot =
            PortalPlacement.defaultSpot(
                playerFloor = HorizontalPoint(viewer.eyeM.x.toDouble(), viewer.eyeM.z.toDouble()),
                forward = HorizontalPoint(viewer.forward.x.toDouble(), viewer.forward.z.toDouble()),
                floorCenter = HorizontalPoint(floor.center.x.toDouble(), floor.center.z.toDouble()),
                floorHalfWidthM = floor.halfWidth.toDouble(),
                floorHalfDepthM = floor.halfHeight.toDouble(),
                floorYM = floor.center.y.toDouble(),
            )
        rig.place(spot, PortalPlacement.yawOfForward(
            HorizontalPoint(viewer.forward.x.toDouble(), viewer.forward.z.toDouble()),
        ), nowNanos)
        egressPortalPlacedScanToken = scanToken
        egressPortalPlacedWhileDocked = docked
        egressPortalNoFloorLoggedScanToken = -1
    }

    /**
     * 本帧的传送门可用性。
     *
     * 组合根只做**汇总**：三项前置条件分别来自停靠锁存、站立判定、出舱交接单，
     * 判定本身在 `egressAvailabilityOf`（纯函数，与 UI / 适配层共用同一份口径）。
     *
     * ## 为什么"没有交接单"就算 `NO_TERRAIN`
     *
     * 出舱要求"窗口的 T3 地形已接管"（`requestEgressToSurface` 的第一条闸）。
     * `lastSurfaceHandover` 为空就是这个条件不满足；把它映射成 `NO_TERRAIN`，
     * 圆盘会显示 `BLOCKED_TERRAIN`（琥珀），玩家看到的是"这里现在出不去" ——
     * 比"发光但按下去被拒"更早给到提示。
     *
     * 坡度不在这里单算：能停靠说明降落判定已经过了 30°（`LandingSite.MAX_SLOPE_DEGREES`），
     * 比出舱的 35° 更严，所以"有交接单 ⇒ 站得住"。
     *
     * @param docked 本帧是否已停靠
     */
    private fun currentEgressAvailability(docked: Boolean): EgressAvailability {
        val spot = egressPortalRig?.spot
        val conditions =
            EgressConditions(
                docked = docked,
                standingInPortal = standingInPortal(spot),
                terrainStandability =
                    if (lastSurfaceHandover != null) {
                        TerrainStandability.STANDABLE
                    } else {
                        TerrainStandability.NO_TERRAIN
                    },
                // 回舱判定在地表 Stage 里算（`EgressPlacement.isAtReturnPoint`）；
                // 舱内这一份只服务出舱，所以恒 false。
                atReturnPoint = false,
            )
        return egressAvailabilityOf(EgressPhase.IN_CABIN, conditions)
    }

    /**
     * 玩家是否站在传送门里（`design/egress.md` §3.3）。
     *
     * 用头部**水平投影**到圆盘中心的平面距离（≤ 0.45 m），不做物理碰撞：
     * 与舷窗同一条理由 —— 便宜、不受 Stage 坐标漂移影响。
     *
     * 脚底高度判据用"眼位 − 站立眼高"与地板比较，容差复用 `FLOOR_LEVEL_BAND_M`（0.20 m）：
     * 蹲下 / 坐到桌面上时眼睛离地板会差出一大截，此时不该算"站在门里"。
     *
     * @param spot 当前摆放位；`null` = 还没摆 ⇒ 不在门里
     */
    private fun standingInPortal(spot: PortalSpot?): Boolean {
        if (spot == null) return false
        val eye = currentEyePositionM()
        val insideFloorBand =
            kotlin.math.abs(eye.y - (spot.floorYM.toFloat() + PORTAL_STANDING_EYE_HEIGHT_M)) <=
                FLOOR_LEVEL_BAND_M
        return EgressPlacement.isStandingInPortal(
            headFloor = HorizontalPoint(eye.x.toDouble(), eye.z.toDouble()),
            portalCenter = spot.centerM,
            insideFloorBand = insideFloorBand,
        )
    }

    /**
     * 把模拟平板搬到**玩家当前视角附近**（默认窗口的按钮走 [TabletTerminalLink] 调到这里）。
     *
     * 行为：
     * 1. 第一次调用时启动头显追踪（`HMDTrackingProvider`），之后复用；
     * 2. 拿到头姿就按"头前 0.75 m、略低于视线、正面朝玩家"摆放（见 [tabletPoseNearViewer]）；
     * 3. 头姿还没到（首帧之前）就先按 Stage 默认前方摆一次，并置 [tabletRefreshPending]，
     *    由帧循环在拿到真实头姿后覆盖 —— 用户点了按钮必须**立刻有反馈**，不能等 1 s 黑屏；
     * 4. 背板还没挂上（面板登记晚于按钮）时只记请求，挂上后补放（见 [sync]）。
     *
     * 幂等：重复点按钮只是把平板再摆一次，不会新建第二块。
     */
    fun showTabletTerminal() {
        tabletTerminalRequested = true
        placeTabletInFrontOfViewer(sourceLabel = "头姿")
    }

    /**
     * 按"玩家当前视角前方"摆一次平板（首次出现与每次召唤走同一条规则）。
     *
     * 读一次头姿；头姿还没到（平台首帧之前）就先按 [HmdPoseSource.DEFAULT_HEAD_POSE]
     * 摆到 Stage 正前方，并置 [tabletRefreshPending]，由帧循环拿到真实头姿后覆盖 ——
     * 点了按钮必须**立刻有反馈**，不能等追踪起来才动。
     *
     * @param sourceLabel 日志里的来源标签，用来区分"召唤"与"首次出现"
     */
    private fun placeTabletInFrontOfViewer(sourceLabel: String) {
        val source = ensureHeadPose()
        val head = source.current()
        if (head == null) {
            tabletRefreshPending = true
            Log.i(TAG_EDITOR_HOST, "TABLET-TERMINAL: 头姿未就绪，先按 Stage 默认前方放置")
            applyTabletPose(HmdPoseSource.DEFAULT_HEAD_POSE, sourceLabel = "默认前方")
            return
        }
        // 平台在 `start()` 后头一秒会给零值占位（KB C34）：这一次是按兜底眼高算的，
        // 真实眼高晚一点才到，挂一次重摆，最终位置才真的贴着玩家眼睛。
        // 注意顺序：`applyTabletPose` 成功时会把 [tabletRefreshPending] 清掉，
        // 所以"沿用兜底值"这件事必须在它之后再写回去。
        val usedFallbackEye = source.lastReadUsedFallbackPosition
        applyTabletPose(head, sourceLabel = sourceLabel)
        tabletRefreshPending = usedFallbackEye
    }

    /**
     * 按一份头姿摆放平板背板。
     *
     * 背板还没挂上时不抛异常、只把 [tabletRefreshPending] 置真，等 [sync] 补挂后重试。
     *
     * @param head 头姿（位置 + 前向，Stage 坐标）
     * @param sourceLabel 日志里的来源标签（"头姿" / "默认前方"）
     */
    private fun applyTabletPose(head: HeadPose, sourceLabel: String) {
        val backplate = tabletBackplate
        if (backplate == null) {
            tabletRefreshPending = true
            if (!tabletMissingLogged) {
                tabletMissingLogged = true
                Log.w(TAG_EDITOR_HOST, "TABLET-TERMINAL: 背板还没挂上，等 sync() 补放")
            }
            return
        }
        // 上一次会话留下的位姿优先（需求 5a）：只在本次会话的第一次摆放时读一次，
        // 之后玩家每次召唤都按"眼前右侧 45°"重新算 —— 否则"召唤"就再也不动了。
        val restored =
            if (tabletPoseRestoredOnce) {
                null
            } else {
                tabletPoseRestoredOnce = true
                CabinLayoutStore.loadTablet(appContext)?.let { stored ->
                    TabletPose(positionM = stored.positionM, facing = stored.facing)
                }
            }
        val pose = restored ?: tabletPoseNearViewer(head.positionM, head.forward)
        runCatching {
                backplate.components[TransformComponent::class.java]?.apply {
                    setPosition(pose.positionM.toVector3())
                    // 背板局部 +Z 是正面；`quatFromTo` 把它转到"平板 → 玩家"的方向
                    setQuaternion(quatFromTo(Vector3.FORWARD, pose.facing.toVector3()))
                }
            }
            .onFailure { Log.w(TAG_EDITOR_HOST, "TABLET-TERMINAL: 摆放失败 -> ${it.message}") }
            .onSuccess {
                tabletRefreshPending = false
                // 记下这次的位置：下次启动沿用它（需求 5a）
                CabinLayoutStore.saveTablet(
                    appContext,
                    CabinLayoutStore.DevicePose(positionM = pose.positionM, facing = pose.facing),
                )
                Log.i(
                    TAG_EDITOR_HOST,
                    "TABLET-TERMINAL: 平板已摆到${if (restored != null) "上次位置" else "玩家右侧 45°"} " +
                        "pos=${pose.positionM.describe()} 朝向=${pose.facing.describe()} 来源=$sourceLabel",
                )
            }
    }

    /**
     * 帧循环里的重试：等到头姿 / 背板可用时把[挂起的请求][tabletRefreshPending]落地。
     *
     * 只有用户点过按钮且上一次没摆成才会有事可做，正常情况下这一行直接返回。
     */
    private fun retryTabletRefresh() {
        if (!tabletRefreshPending) return
        val source = headPose ?: return
        val head = source.current() ?: return
        // 平台还在给零值占位：这一帧的"头位"仍是兜底值，摆了也是同一个位置，
        // 等真实眼高到了再摆（否则每帧都会打一行日志，且位置不会变）
        if (source.lastReadUsedFallbackPosition) return
        applyTabletPose(head, sourceLabel = "头姿（延迟到达）")
    }

    /**
     * 取（必要时启动）头姿来源。
     *
     * 天球跟眼与平板摆位用的是**同一个** provider：开两个 provider 会各占一份追踪会话
     * （`HMDTrackingProvider.start()` 不是幂等共享的），而且两份位姿可能差一帧。
     *
     * @return 可读的头姿来源；启动失败时也返回实例，`current()` 会一直给 `null`，
     *   调用方退回兜底眼位
     */
    private fun ensureHeadPose(): HmdPoseSource {
        headPose?.let { return it }
        return HmdPoseSource().also {
            it.start()
            headPose = it
        }
    }

    /**
     * 当前眼睛位置（米，Stage 坐标）：天球跟眼的输入。
     *
     * ## 节流与兜底
     *
     * - 按 [EYE_SAMPLE_INTERVAL_NANOS]（10 Hz）读一次头姿，其余帧直接返回上次的值；
     * - 头姿还没到（首帧之前）、平台给零值占位、或 provider 启动失败时，
     *   保持上一次的**有效**眼位（初值 = `playerEyePositionM()`），
     *   绝不把头显的 `(0,0,0)` 当眼睛 —— 那会把球心搬到地板上。
     *
     * ## 为什么读 10 Hz 就够
     *
     * 球心只在走过 1 cm 时才写 ECS（`SkyEyeAnchor.SNAP_METERS`）。按步行 1.4 m/s 算，
     * 10 Hz 采样意味着最多滞后 14 cm 的球心位置 —— 在 10 m 半径上是 0.8° 的偏移，
     * 而球的**方向**（这才是玩家看的）完全不受影响（眼睛与球心都平移，方向不变）。
     *
     * @return 眼睛位置（米，Stage 坐标）
     */
    fun currentEyePositionM(): Vec3 {
        // 2026-11-03：每帧读眼位（去掉 10 Hz 节流），配合 SkyEyeAnchor 跟死消卡顿
        lastEyeSampleNanos = System.nanoTime()
        val head = ensureHeadPose().current() ?: return eyePositionM
        if (headPose?.lastReadUsedFallbackPosition == true) return eyePositionM
        if (head.positionM != eyePositionM) {
            eyePositionM = head.positionM
            eyeSampleCount++
            if (eyeSampleCount <= EYE_LOG_VERBOSE_LIMIT || eyeSampleCount % EYE_LOG_EVERY == 0) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "EYE: 眼位更新为 ${eyePositionM.describe()}（第 $eyeSampleCount 次采样）",
                )
            }
        }
        return eyePositionM
    }

    /**
     * 场景容器与面板实体就绪（`SpatialView` 的 `initial`）。
     *
     * 面板实体可能还没登记好（重组顺序不保证），此时只存下内容容器，
     * 由 [sync] 在后面的调用里补挂。
     *
     * @param content 场景内容容器
     * @param panelEntity `attachments.entity(SETTINGS_TABLET_KEY)`；可能为 null
     */
    fun bindContent(content: SpatialViewContent, panelEntity: Entity?) {
        // 场景容器可能被换掉（Stage 重建）：旧容器上的模型必须**先摘再关**，
        // 否则新容器里会留着一个指向已死资源的实体（BUG-0091 的形态）
        if (this.content !== content) {
            runCatching { warpApproachRig?.close() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "WARP-APPROACH: 换容器时释放失败 -> ${it.message}") }
            warpApproachRig = null
            runCatching { galaxyDepartureRig?.close() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "GALAXY-DEPARTURE: 换容器时释放失败 -> ${it.message}") }
            galaxyDepartureRig = null
            // 传送门圆盘挂在旧容器上：同样先摘再关，否则新容器里会留着指向已死资源的实体
            runCatching { egressPortalRig?.close() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "PORTAL: 换容器时释放失败 -> ${it.message}") }
            egressPortalRig = null
            egressPortalPlacedScanToken = -1
            egressPortalPlacedWhileDocked = false
            egressPortalNoFloorLoggedScanToken = -1
        }
        this.content = content
        this.panelEntity = panelEntity
        if (panelEntity == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 面板实体未就绪，等下一次同步再挂背板")
        }
        // 星图沙盘要往场景里挂实体，同样得等这个容器：星表可能还在后台解析，
        // `attachContent` 只换引用并触发补建，不会在主线程读表
        starMapHost.attachContent(content)
        // 壳体模型在后台加载（冷启动实测 971–1002 ms，会卡住主线程，见 `loadTabletShellAsync`）。
        // 加载完成或失败都会回调 `sync()`，那时才把面板挂上去。
        startTabletShellLoad()
        sync()
        // 场景就绪 = 可以接指令了：摆位要往场景里挂天体，太早发来的指令没有落点。
        // 只在可调试包里真正起线程（release 包也没有 INTERNET 权限）。
        startDebugCommandServerIfDebuggable()
    }

    /**
     * 星图控制面板实体就绪（`attachments.entity(STAR_MAP_PANEL_KEY)`）。
     *
     * 与 [bindContent] 同一个时刻取、分开传：面板实体由平台在 attachments 作用域里
     * 按 key 创建，与场景容器不是同一次回调的产物，合进一个参数会让"其中一个先到"
     * 变成"两个都算没到"。
     *
     * 必须排在 [bindContent] 之后：面板要挂到背板下，而背板要进场景容器。
     *
     * @param panelEntity 面板实体；`null` 表示 key 没对上或时序不对
     */
    fun bindStarMapPanel(panelEntity: Entity?) {
        starMapHost.bindPanel(panelEntity)
    }
    /**
     * 房间扫描产出到达（`UniverseStage` 的扫描协程调用）。
     *
     * 四态与几何一起收：状态决定平板显示什么（扫描中 / 就绪 / 无墙 / 无权限），
     * 几何只在就绪时才用来建编辑器场景。
     *
     * ## 演示房间的优先级
     *
     * 玩家选了演示房间之后，可能还有一次早先发出的真实扫描在飞。那条结果**不能**把
     * 演示几何换掉（否则玩家刚看好的窗会随着一次旧扫描消失）。规则：
     *
     * - 真实扫描成功（有可承载的墙）⇒ 无条件切回真实房间（这是玩家想要的）；
     * - 真实扫描失败且当前不在"重新扫描"过程中 ⇒ 丢弃，只打一行日志；
     * - 真实扫描失败但玩家刚点了「重新扫描」（状态已打回 SCANNING）⇒ 照实更新状态，
     *   几何仍用演示房间（编辑器不断），`usingDemoRoom` 保持 true 直到真扫成功。
     *
     * @param outcome 扫描四态 + 成功时的几何
     */
    fun supplyRoom(outcome: RoomScanOutcome) {
        val realReady = outcome.status.isReady
        if (usingDemoRoom && !realReady && roomScanStatus.phase != RoomScanPhase.SCANNING) {
            Log.i(
                TAG_EDITOR_HOST,
                "ROOM-SCAN: 当前是演示房间，忽略过期的扫描结果（相位=${outcome.status.phase}）",
            )
            return
        }
        roomScanStatus = outcome.status
        outcome.scan?.let { scan = it }
        if (realReady) {
            if (usingDemoRoom) {
                // 演示房间的窗挂在演示几何的平面 id 上，对真实房间毫无意义：
                // 先整批丢掉，再让 `sync()` 走"恢复存档 → 否则装默认窗"的正常顺序。
                // 不清掉的话 `restorePortholesIfNeeded` 会因为"注册表非空"而跳过恢复。
                val demoRecords = registry.snapshot()
                if (demoRecords.isNotEmpty()) {
                    registry.restore(emptyList(), registry.peekNextId())
                    Log.i(
                        TAG_EDITOR_HOST,
                        "ROOM-SCAN: 退出演示房间，丢弃 ${demoRecords.size} 扇演示窗（随后按存档恢复）",
                    )
                }
                usingDemoRoom = false
            }
        }
        Log.i(TAG_EDITOR_HOST, "ROOM-SCAN: ${outcome.status.readout()}")
        if (outcome.scan == null) {
            Log.w(TAG_EDITOR_HOST, "ROOM-SCAN: 没有房间几何（${outcome.status.detail}），组合舷窗暂不生成")
        }
        scanToken++
        sync()
    }

    /**
     * 玩家点了「重新扫描」（平板失败态 / `room retry`）。
     *
     * 只做两件事：状态立刻打回 [RoomScanPhase.SCANNING]（按钮变灰、文案回到"正在扫描"），
     * 令牌 +1 触发 `UniverseStage` 重跑扫描。**不阻塞等待**：扫描本身有 10–16 s 的超时，
     * 超时也会给出失败态，不会回到"永远正在扫描"。
     */
    fun retryRoomScan() {
        if (roomScanStatus.phase == RoomScanPhase.SCANNING) {
            Log.i(TAG_EDITOR_HOST, "ROOM-SCAN: 已经在扫描中，忽略重复的重试请求")
            return
        }
        roomScanStatus = RoomScanStatus.SCANNING
        roomScanRetryToken += 1
        Log.i(TAG_EDITOR_HOST, "ROOM-SCAN: 玩家请求重新扫描（第 ${roomScanRetryToken} 次）")
    }

    /**
     * 玩家点了「使用演示房间」（平板失败态 / `room demo`）。
     *
     * 演示房间是**临时平台**：不读存档、不写存档（见 [usingDemoRoom]），
     * 玩家在这里做的编辑不会被保存，重启后仍从真实存档开始。
     *
     * 为什么要先清空注册表：演示房间的四面墙是程序生成的，真实布置的平面 id 在这里
     * 一个都对不上 —— 留着它们只会得到一堆"悬浮玻璃"，看起来像布置被弄坏了。
     * 清空之后走正常流程（注册表为空 ⇒ 装默认整墙观察窗），演示房间才有可看的东西；
     * 同时把"恢复存档"的闸门重新打开，退出演示房间时能原样恢复玩家的真实布置。
     */
    fun useDemoRoom() {
        if (!usingDemoRoom) {
            val live = registry.snapshot()
            if (live.isNotEmpty()) {
                registry.restore(emptyList(), registry.peekNextId())
                portholeRestoreAttempted = false
                Log.i(
                    TAG_EDITOR_HOST,
                    "ROOM-SCAN: 进入演示房间，先移出 ${live.size} 扇真实布置" +
                        "（不落盘，退出时按存档恢复）",
                )
            }
        }
        val demo = demoRoomScan()
        // 先置 true 再动注册表：注册表变更会触发"待落盘"标记，
        // 而落盘闸门正是看这个字段（见 `writePortholes`）。
        usingDemoRoom = true
        scan = demo
        roomScanStatus = RoomScanStatus.of(demo)
        scanToken += 1
        Log.i(
            TAG_EDITOR_HOST,
            "ROOM-SCAN: 玩家选择演示房间（${demo.walls.size} 面墙 / " +
                "${demo.horizontalSurfaces.size} 个水平面）→ 不读不写舷窗存档",
        )
        sync()
    }

    /**
     * 起一次平板壳体的后台加载（幂等）。
     *
     * 为什么不让 [attachSettingsTablet] 自己加载：它是同步函数，而 `Entity.load` 实测
     * 在冷启动这台模拟器上要 **1.0 s 上下**（2026-11-08 两次实测 971 / 1002 ms；修复前那版
     * 未接入异步加载时实测过 **6005 ms**），会把主线程卡住，等于掉几十帧。
     * 所以拆成"后台加载 → 回调 sync → 挂载"，面板因此晚约 1 s 才出现，
     * 但**期间主线程不阻塞**，而且平板本来就是"召唤"出来的，玩家看不到这 1 s。
     *
     * 注意"加载完成"≠"挂上的是 GLB"：`tabletShell == null` 时走盒体降级，
     * 面板的 `z / scale` 会是 `0.007 / 1.0` 而不是 `0.014 / 2.0`，
     * 日志 `TABLET: 面板变换` 就是用来一眼分辨走了哪条路径的。
     *
     * 加载完成 / 失败后都在主线程回调 [sync]（`Dispatchers.Main.immediate` 保证）。
     */
    private fun startTabletShellLoad() {
        if (tabletShellJob != null) return
        val scope =
            tabletShellScope
                ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
                    tabletShellScope = it
                }
        tabletShellJob =
            scope.launch {
                val shell = loadTabletShellAsync()
                if (shell == null) {
                    tabletShellFailed = true
                    Log.w(TAG_EDITOR_HOST, "TABLET-TERMINAL: 壳体加载失败，改用盒体背板")
                } else {
                    tabletShell = shell
                }
                // 壳体就绪（或判定失败）才可能挂上：立刻补一次，否则要等下一次房间扫描
                sync()
            }
    }

    /**
     * 星空贴图与星表到达（`content` lambda 里生成后回传）。
     *
     * @param starTexture 银河带贴图
     * @param stars 恒星表（几何星点用）；为 null 时只有银河带
     * @param deepSkyCatalog 深空天体表（星系 / 星云 / 星团 / 星系团）；为 null 时跳过这一层
     */
    fun supplyAssets(
        starTexture: TextureResource,
        stars: StarCatalog?,
        deepSkyCatalog: DeepSkyCatalog? = null,
    ) {
        // 只在这一处把天空贴图写进字段；带身份哈希，便于和 `closeSkyTexture` 的日志对账
        // （BUG-0084 两次复现都靠"同一个哈希被关后又被用"定位）。
        if (texture !== starTexture) {
            Log.i(
                TAG_EDITOR_HOST,
                "MILKYWAY: supplyAssets 注入贴图 identity=${System.identityHashCode(starTexture)}",
            )
        }
        texture = starTexture
        catalog = stars
        deepSky = deepSkyCatalog
        targetFinder = deepSkyCatalog?.let { DeepSkyTargetFinder(it) }
        // 只有**建表输入真的变了**才重建目标表。`content` lambda 每次重组都会重跑
        // （见 `UniverseStage`），旧实现无条件重建：一次 800 群展开 = 主线程 5 s 以上，
        // 任何一次重组都会弹「无响应」（BUG-0111）。
        // 判据用"当前表是谁建的"而不是另存指纹：`ensureChartTargeting` / `warpTargetingOrBuild`
        // 也会建表，另存指纹会让它们在切换场景后再白建一遍（实测两次 0.9 s）。
        val chart = starMapHost.catalog
        val virtualBodies = universeDataSettings.virtualBodiesEnabled
        val needsTargetTable =
            warpTargeting == null ||
                warpTargetingFromChart != (chart != null) ||
                chartTargetingBuiltFrom !== chart ||
                chartTargetingVirtualBodies != virtualBodies
        if (needsTargetTable) {
            // 星表还在读时 `buildWarpTargeting` 返回 null（见那里的注释）：保留旧的，不要清空
            warpTargeting = buildWarpTargeting(deepSkyCatalog, reason = "supplyAssets") ?: warpTargeting
        }
        sync()
    }

    /**
     * 由深空星表建跃迁目标表（团 + 程序化成员）。
     *
     * 星表没到（或没有带距离的团）时返回 `null`：此时驾驶台照常能飞，
     * 只是没有目标锁定与跃迁时间线，**不能**因此让整个场景起不来。
     *
     * @param catalog 深空星表
     * @param reason 建表来源（只进日志）：`supplyAssets` / `按需补建` / `建会话前换星图表`。
     *   有了它才能从日志判断"这次是不是又白建了一遍"（BUG-0111 的复测判据之一）
     */
    private fun buildWarpTargeting(catalog: DeepSkyCatalog?, reason: String): WarpTargeting? {
        // 宇宙结构以**星图星表**为唯一锚点（2026-11-13 决定）：星图上每一颗光点都是
        // 一个能锁、能跃迁、能落地的目标。两套目标表并存会让"星图上锁了谁"与
        // "飞过去落在哪"对不上（`WarpLanding` 靠 id 链条找成员与上级）。
        // 星表还在读（模拟器实测 4.4 s）时**先不建表**：那时建出来的一定是下面那条
        // 深空星表降级表（9 805 条），而它马上会被星图表替换掉 —— 更糟的是飞行会话
        // 只认创建时那一张表，星图锁定的 `chart:group/...` 在这张旧表里根本查不到，
        // 表现为"星图上锁了目标，驾驶台显示 -、落点解析不出来"。
        // 判据是"没读完且没被判失败"，两者都在 `StarMapSandboxHost` 里（见 catalogUnavailable）。
        val chart = starMapHost.catalog
        if (chart == null && !starMapHost.catalogUnavailable) return null
        val startedNanos = System.nanoTime()
        if (chart != null) {
            val virtualBodies = universeDataSettings.virtualBodiesEnabled
            val chartTargets = ChartUniverse.expand(chart, virtualBodies = virtualBodies)
            if (chartTargets.isNotEmpty()) {
                warpTargetingFromChart = true
                chartTargetingBuiltFrom = chart
                chartTargetingVirtualBodies = virtualBodies
                val expansion =
                    if (virtualBodies) {
                        "每群 1 星系 × ${ChartUniverse.SYSTEMS_PER_GROUP} 行星系"
                    } else {
                        "关闭虚拟天体：每群只有它自己（停靠层级上延到群）"
                    }
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP: 目标表 ${chartTargets.size} 个（星图星表 ${chart.groups.size} 群中" +
                        "分层抽样 ${ChartUniverse.CLUSTER_BUDGET} 群 · $expansion）· " +
                        "建表耗时 ${(System.nanoTime() - startedNanos) / 1_000_000} ms · 来源 $reason",
                )
                // 具名致密天体（天鹅座 X-1 等）不在星表里，单独接在星图目标之后：
                // 它们是**可搜索、可锁定、可跃迁**的行星系目标，parentId 写母星系。
                return WarpTargeting(chartTargets + CompactRemnantCatalog.warpTargets())
            }
        }
        val clusters = ProceduralUniverse.clusterTargets(catalog)
        if (clusters.isEmpty()) return null
        val virtualBodies = universeDataSettings.virtualBodiesEnabled
        val all = ProceduralUniverse.expand(clusters, virtualBodies)
        // 降级表：记下"这张表不是星图表"，否则 `supplyAssets` 会以为表还是星图表而不重建
        warpTargetingFromChart = false
        chartTargetingBuiltFrom = null
        chartTargetingVirtualBodies = null
        Log.i(
            TAG_EDITOR_HOST,
            "WARP: 目标表 ${all.size} 个（降级：深空星表 团 ${clusters.size} · " +
                if (virtualBodies) {
                    "每团星系 ${ProceduralUniverse.GALAXIES_PER_CLUSTER} · " +
                        "每星系恒星系 ${ProceduralUniverse.SYSTEMS_PER_GALAXY}）"
                } else {
                    "关闭虚拟天体：不展开成员）"
                } +
                " · 建表耗时 ${(System.nanoTime() - startedNanos) / 1_000_000} ms · 来源 $reason",
        )
        // 降级表同样接具名致密天体：星图星表拿不到时它们仍然要能搜、能锁、能跃迁。
        return WarpTargeting(all + CompactRemnantCatalog.warpTargets())
    }

    /**
     * 保证 [warpTargeting] 是**星图星表**建的（建飞行会话之前调用一次）。
     *
     * ## 为什么必须在这里做，而不是等下一次 `supplyAssets`
     *
     * 实测 2026-11-13（模拟器）：`supplyAssets` 在 0.96 s 到达，星表 4.4 s 才读完，
     * 会话 1.88 s 就建好了 —— 会话拿到的是 9 805 条的**降级表**，而 10.4 s 才建出的
     * 星图表只被赋给了字段，没有任何人读它。表现就是"星图上锁定了目标，
     * 驾驶台显示 `-`、落点解析不出成员"。
     *
     * 星表在会话创建前刚就绪时这里会重建一次；星表根本拿不到时保持降级表不变
     * （`catalogUnavailable`）。已经建好的会话不会被换表 —— 那时玩家可能已经锁了目标，
     * 换掉会让"锁着的那个"在新表里失去成员关系。
     */
    /**
     * 拿跃迁目标表：没有就**当场补建一次**。
     *
     * ## 为什么需要"当场补建"
     *
     * 实测 2026-11-15（模拟器）：星图星表 6.2 s 才就绪，而飞行会话 2.7 s 就建好了，
     * [ensureChartTargeting] 那一次补建发生在星表之前，于是 `warpTargeting` 一直是
     * `null` —— 表现是 `warp lock` 永远回「星表未就绪」、程序化天图演示也起不来。
     * 表本身是纯数据（id → 目标），飞行会话只在锁定时收到**单个目标对象**，
     * 所以晚补建一次不会让会话拿到两张不同的表。
     *
     * 只建一次：建成功后写入字段，后续调用直接返回。
     */
    private fun warpTargetingOrBuild(): WarpTargeting? {
        warpTargeting?.let { return it }
        val built = buildWarpTargeting(deepSky, reason = "按需补建") ?: return null
        warpTargeting = built
        Log.i(TAG_EDITOR_HOST, "WARP: 目标表补建完成（${built.targets.size} 个，星图=${warpTargetingFromChart}）")
        // 目标表晚于会话建好时（星表 4–6 s 才就绪），返航目标会在这张新表里丢失：
        // 重新按当前全局位置登记一次，否则 `target find Milky` 在开局永远查不到。
        refreshReturnTargetsAfterTargetingBuild()
        // 返回**字段**而不是 `built`：上面那次登记可能刚把返航目标并进表里。
        return warpTargeting
    }

    /**
     * 目标表刚建好 / 换过之后，按**当前全局位置**重新登记返航目标。
     *
     * 只在表重建后调用（一次跃迁一轮），不在每帧路径上。
     */
    private fun refreshReturnTargetsAfterTargetingBuild() {
        val session = flight ?: return
        val chart = starMapHost.shipChartPositionOf(session.location) ?: return
        updateHomeReturnTargets(
            session,
            UniversalPosition.ofMegaparsecs(chart.x, chart.y, chart.z),
            force = true,
        )
    }

    private fun ensureChartTargeting() {
        if (warpTargetingFromChart) return
        if (starMapHost.catalog == null) return
        buildWarpTargeting(deepSky, reason = "建会话前换星图表")?.let { warpTargeting = it }
    }

    /**
     * 锁定前**按需补表**：把目标所属的星系群展开进飞行会话的目标表（2026-11-16，BUG-0107）。
     *
     * ## 为什么必须补
     *
     * 星表有 38 053 个星系群，目标表只展开抽样出来的
     * [ChartUniverse.CLUSTER_BUDGET]（800）个：`ChartUniverse.targetsOf` 一次只给 10 条，
     * 全局展开会把一体机的堆吃光。而玩家在星图上锁的是**任意一个光点**，
     * 抽样外的群在表里没有成员 —— 抵达那一刻 `childrenOf` 为空，
     * 下潜判定拿不到下一级，锁定被当成"错过"清掉（"只降一档目标就丢了"）。
     *
     * ## 为什么在锁定这一刻补
     *
     * 那时才知道"要哪一群"，一次 10 条、重建一次索引（约 1 ms），
     * 不在每帧路径上。补过一次之后再锁同一群就是幂等的（按 id 去重）。
     *
     * @param session 飞行会话（唯一持有目标表的地方）
     * @param target 即将锁定的目标
     * @return 新增条数（0 = 不需要补 / 表里已有 / 不是星图目标）
     */
    private fun registerChartGroupForLock(session: FlightSession, target: WarpTarget): Int {
        val pgc = StarMapTargets.pgcOf(target.id) ?: return 0
        val group = starMapHost.catalog?.groupOf(pgc) ?: return 0
        // 关闭虚拟天体时只并入群本身（`targetsOf` 不再造成员星系 / 行星系），
        // 于是锁定任何抽样外的群同样能停靠，只是停在群这一级
        val added =
            session.addWarpTargets(
                ChartUniverse.targetsOf(
                    group,
                    virtualBodies = universeDataSettings.virtualBodiesEnabled,
                ),
            )
        if (added > 0) {
            Log.i(
                TAG_EDITOR_HOST,
                "WARP: 补表 PGC $pgc → 新增 $added 条（锁定 ${target.id} ${target.kind.label}）",
            )
        }
        return added
    }

    /**
     * 按 id 在**星表**里解析一个星图目标（不依赖抽样目标表）。
     *
     * 只认 `chart:group/…` 三种 id（群 / 中心星系 / 行星系）：
     * 它们正是 [ChartUniverse.targetsOf] 会展开出来的那三条路径，
     * 所以补表之后 `targetById` 也一定查得到同一个对象。
     *
     * @param id 目标 id
     * @return 目标；不是星图 id / 星表未就绪 / 群不在表里时返回 `null`
     */
    private fun chartTargetById(id: String): WarpTarget? {
        val pgc = StarMapTargets.pgcOf(id) ?: return null
        val group = starMapHost.catalog?.groupOf(pgc) ?: return null
        // 与目标表用同一个开关：关闭虚拟天体时 `targetsOf` 只给群本身，
        // 于是 `/g0` `/s0` 这种成员 id 在真实模式下解析不出来 —— 这是**预期的**（那种层级不存在）
        return ChartUniverse
            .targetsOf(group, virtualBodies = universeDataSettings.virtualBodiesEnabled)
            .firstOrNull { it.id == id }
    }

    /**
     * 调试：开局姿态对齐到**最近的真实星系团**（[DEBUG_WARP_AIM_TARGET]）。
     *
     * 只挑星系团：它们是星表里唯一带真实距离的一层，也是"团外深空"唯一能锁的层级，
     * 所以对准它才能从开局直接进入 M3 的捕获链。
     *
     * @param targeting 跃迁目标表；`null` 或开关关闭时返回 `null`，调用方回退到默认朝向
     * @return 船头指向该团的姿态；没有可瞄准的团时为 `null`
     */
    private fun warpAimAttitude(targeting: WarpTargeting?): FlightQuat? {
        if (!DEBUG_WARP_AIM_TARGET) return null
        val target =
            targeting?.targets
                ?.filter { it.kind == WarpTargetKind.GALAXY_CLUSTER }
                ?.minByOrNull { it.distanceLightYears }
                ?: return null
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-AIM: 船头对准 ${target.name} 距离=${formatWarpDistance(target.distanceLightYears)}",
        )
        // 与 `initialShipAttitude()` 同一条路径（最小旋转），只是目标从银心换成这个团
        return FlightQuat.aligning(from = Vec3.FORWARD, to = target.direction)
    }

    /**
     * 调试：把飞船摆在**一颗主序星的正前方**，并把该行星系的天体挂到窗外
     * （[DEBUG_START_IN_FRONT_OF_STAR]）。
     *
     * ## 为什么写 `arrivedSystem` / `arrivedBodies`
     *
     * 场景会重建（换星空贴图、改设置都会走 `sync()`），重建后天体层是靠
     * `if (arrivedBodies.isNotEmpty()) space.showSkyBodies(arrivedBodies)` 重新挂上的。
     * 只调 `showSkyBodies` 而不写这两个字段，第一次重建后恒星就没了 ——
     * 表现为"看着看着窗外突然空了"，很容易被误判成渲染缺陷。
     *
     * ## 系统怎么挑
     *
     * 从 [DEBUG_STAR_SYSTEM_ID_PREFIX] 往后试，取第一个中心天体是**主序星**的系统。
     * 黑洞 / 中子星系统在这个调试场景下没有意义：窗外是黑点或蓝白亮点，
     * 看不出"恒星前方"该有的观感，也看不出将来球面代理的边缘。
     *
     * @param distanceAu 观测距离（AU）；落点距离见 [DEBUG_STAR_VIEW_DISTANCE_AU]
     */
    private fun installDebugStarAhead(distanceAu: Double = DEBUG_STAR_VIEW_DISTANCE_AU) {
        installDebugCenterBodyAhead(
            system = debugCenterSystem(preferCompact = false),
            distanceAu = distanceAu,
            tag = "调试恒星",
        )
    }

    /**
     * 调试：把飞船摆在**一个致密中心天体（黑洞 / 中子星）的正前方**
     * （[DEBUG_START_IN_FRONT_OF_COMPACT]）。
     *
     * ## 距离为什么必须由角径反算
     *
     * 中子星半径 12 km、恒星的兜底距离 0.0103 AU 下它的半角只有 0.0002° ——
     * 窗外等于什么都没有。而产品路径上中心天体的距离就是按"想要 14° 半角"
     * 反算的（`SystemSkyLayout.arrivalDistanceAu`），这里用同一个纯函数，
     * 调试看到的角径与真实抵达一致。
     */
    private fun installDebugCompactAhead() {
        val system = debugCenterSystem(preferCompact = true)
        installDebugCenterBodyAhead(
            system = system,
            distanceAu = SystemSkyLayout.arrivalDistanceAu(system),
            tag = "调试致密中心",
            // 开局这个入口就是为了看"跃迁突脸"那一帧构图（结构包络 vs 本体角径），
            // 必须把船搬进这个系；`star <距离AU>` 指令仍是旧语义（只挂天体层）。
            moveShip = true,
        )
    }

    /**
     * 把一个系统的中心天体挂到窗外正前方（两个调试入口共用）。
     *
     * @param system 行星系
     * @param distanceAu 观测距离（AU）：它决定中心天体的物理张角
     * @param tag 日志标签（"调试恒星" / "调试致密中心"）
     * @param moveShip 是否把飞船**搬进这个系**并停在 [distanceAu] 上。
     *   默认 `false` = 旧语义：只挂天体层、不动系内船位（`star <距离AU>` 指令依赖这一点，
     *   它验的是"天体层本身"，改了会把玩家从当前系统踢走）。
     *   `true` 时下一帧的 `updateCruiseSkyBodies` 才会按**这个系**算摆位，
     *   否则它会按旧系统的船位重算、把刚挂上的中心天体顶掉。
     */
    private fun installDebugCenterBodyAhead(
        system: PlanetarySystem,
        distanceAu: Double,
        tag: String,
        moveShip: Boolean = false,
    ) {
        // 调试摆位 = 一次瞬移：先清掉上一个系的降落状态（BUG-0176）
        resetLandingForDebugTeleport()
        // 船头方向：与 `initialAttitude = IDENTITY` 配套，天球 +前 = 窗外正中
        val centerDirection = Vec3.FORWARD
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, distanceAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [$tag] ${system.id} 没有可画的天体")
            return
        }

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline = String.format(
            java.util.Locale.US,
            "调试 · %s 前方 %.3f AU",
            system.star.label,
            distanceAu,
        )
        space?.showSkyBodies(bodies)
        // 星体锁定候选一起换上：不然调试时想切到本系行星没有任何入口
        flight?.setSystemBodies(
            systemBodyTargetsOf(system, bodies, distanceAu),
        )
        // 运行时指令可能从任意姿态发出：把"天球 +前 = 窗外正中"这条约定重新立起来
        flight?.resetShipAttitude(FlightQuat.IDENTITY)

        // 船必须**真的搬进这个系**，并停在到站距离上。
        //
        // 只挂天体层而不写船位时，下一帧的 `updateCruiseSkyBodies` 会按**旧系统**的船位重算一遍，
        // 把刚挂上的致密中心顶掉 —— 2026-11-26 实测就是日志里的
        // `中心天体摆位 38.62°(结构物理) 本体=38.62° 射流=false`：画的是旧系统那颗主序星，
        // 中子星射流自然一层都没挂上。
        //
        // 档位取**亚光速并当场归零**：到站距对中子星是 48R/tan30° ≈ 83 R（这颗星约 986 km），
        // 超巡档一帧就是几十公里，会被贴地接管抢走画面，取到的就不是"跃迁突脸"这一帧了。
        if (moveShip) {
            flight?.let { session ->
                session.forceLocationForDebug(session.location.copy(systemId = system.id))
                session.setTier(ThrottleTier.SUBLIGHT)
                session.haltForwardSpeed()
            }
            // 系内局部原点就是中心天体；船放 −Z 侧 ⇒ 天体在 +Z，映射到窗外正中（与行星摆位同一套约定）
            systemCruise = SystemCruiseState(xAu = 0.0, yAu = 0.0, zAu = -distanceAu)
            cruiseStarDirection = centerDirection
            cruiseSystem = system
            cruiseArrivalDistanceAu = distanceAu
            orbitRingRefresh.reset()
            surfaceContactLatched = false
        }

        val star = bodies.first()
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [$tag] ${system.id} 星=${system.star.label} " +
                "中心=${system.centerKind} 半径=${"%.2f".format(system.centerRadiusSolar)}R☉ " +
                "距离=${"%.3f".format(distanceAu)}AU " +
                "显示半角=${"%.2f".format(star.halfAngleDegrees)}° " +
                "天体=${bodies.size} 方向=${centerDirection.describe()}",
        )
    }

    /**
     * 调试：把飞船摆在**某颗行星的近旁**并以超巡档起步（[DEBUG_START_NEAR_PLANET]）。
     *
     * ## 它验的是哪条代码路径
     *
     * 除了「起始船位 / 层级 / 档位」这三项是摆出来的，之后每一帧都走产品分支：
     * `advanceSystemCruise` → 引力井限速 → `SurfaceProximity` 钳制 → `SURFACE-GATE` →
     * `PortholeSpace.updateCruiseSkyBodies` → 行星升格 T1 代理。
     *
     * ## 船位怎么定
     *
     * 行星在系内局部坐标里位于黄道面 `(a·cosφ, 0, a·sinφ)`（见
     * [SystemSkyFromCruise.planetCentersLocalAu]），局部 +Z 映射到窗外正中。
     * 把船放在行星局部坐标的 `−Z` 侧、距离 `d = R / sin(半角)`，
     * 于是「船 → 行星」正好是 +Z，行星落在窗外正中，物理半角就是传入的半角。
     *
     * ## 为什么必须写 `location`
     *
     * [advanceSystemCruise] 的第一句是 `session.location.systemId == null` 就返回 ——
     * 层级是"我在哪"的唯一真相，只摆船位不写层级的话超巡积分根本不会跑。
     *
     * @param halfAngleDegrees 期望的行星**物理**半角（度）：船位由它反解。
     *   默认取 `DEBUG_START_NEAR_PLANET` 的验收值
     * @param requestedPlanetIndex 行星下标；`null` = 自动挑半长轴最大（最外侧）那颗
     * @return 摆到的行星名；摆不成（没有行星 / 没有可画的天体）时 `null`
     */
    private fun installDebugPlanetAhead(
        halfAngleDegrees: Double = DEBUG_PLANET_VIEW_HALF_ANGLE_DEG,
        requestedPlanetIndex: Int? = null,
        /**
         * 直接给"船心距天体中心"（米）；非 `null` 时**不用**半角反解距离。
         *
         * 贴地摆位必须走这一条：船可以落在平均球面**以下**（盆地里离地 9 m 就是这种情况），
         * 而 `d = R/sinθ` 在 `d < R` 时没有解（θ 会超过 90°）。
         */
        centerDistanceM: Double? = null,
        /**
         * 摆位后要设的船体姿态；`null` = 单位阵（旧行为）。
         *
         * 贴地摆位必须传一个**把局部上方向摆到 Stage +Y** 的姿态：单位阵时"球心→船"
         * （子点外法线 = 局部 −Z）恰好落在 Stage −Z，而舷窗也朝 Stage −Z ⇒ 舷窗正对天顶，
         * 窗外只有大气穹顶、看不到地面（2026-11-17 实测 `窗外·上=0.994`，BUG-0124）。
         */
        shipAttitude: FlightQuat? = null,
        /**
         * 船所在的**子点方向**（天体坐标，单位外法线）；`null` = 局部 `−Z`（旧行为）。
         *
         * ## 为什么必须有这个参数
         *
         * 船位原来写死成 `centerLocal − (0,0,d)`，于是"脚下那一点"永远是局部 `−Z`
         * （= 0°N 180°E 的太平洋深海盆地）。而 `land` 的落点补偿是按**给定经纬度**采的地形高 ——
         * 两者不是同一个点时，补偿量算在了别处：2026-11-20 实测把落点改成撒哈拉后，
         * 船仍被摆在太平洋上方，读数 `离地 4392 m`（= 150 m + 海盆 4242 m），
         * 自动降落判 `TOO_HIGH`，真实反照率途径看起来像"没生效"。
         *
         * 传了本参数时船位沿这个方向摆，`installDebugLand` 的经纬度落点才真的成立。
         */
        subPointDirection: DoubleVec3? = null,
    ): String? {
        resetLandingForDebugTeleport()
        val system = debugPlanetSystem()
        // 挑**最外侧**那颗：离恒星最远 = 主星角径最小 = 旧实现在这里必然早退，
        // 正好检验「行星代理与中心体怎么画解耦」这条修复
        val planetIndex =
            requestedPlanetIndex ?: system.planets.indices.maxByOrNull { system.planets[it].semiMajorAxisAu }
        val planet = planetIndex?.let { system.planets.getOrNull(it) }
        if (planetIndex == null || planet == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试行星近旁] ${system.id} 没有行星，无法摆位")
            return null
        }
        val centerDirection = Vec3.FORWARD
        val arrivalAu = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, arrivalAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试行星近旁] ${system.id} 没有可画的天体")
            return null
        }
        // 行星中心用**双精度**：`planetCentersLocalAu` 是它的 float 投影（1 AU 处 ULP ≈ 9 km，
        // 在 0.1 AU 处仍有数十米~公里级），拿它当摆位基准会让"离地 9 m"偏出十几米。
        // 与近域接触判定（`SurfaceContact`）/ T3 锚点链（`surfaceBandGeometryOf`）同一个量。
        val centerLocal = SystemSkyFromCruise.planetCentersLocalAuDouble(system)[planetIndex]
        val radiusAu = PlanetLanding.surfaceRadiusAuOf(planet)
        // 半角与距离二选一：给了距心就用距心（贴地路径），否则按半角反解。
        val halfAngleDeg =
            centerDistanceM?.let {
                Math.toDegrees(asin((radiusAu * METERS_PER_AU / it).coerceIn(0.0, 1.0)))
            } ?: halfAngleDegrees
        // 反解必须与角径定义一致：θ = asin(R/d) ⇒ d = R / sinθ。
        // 用 R/tanθ（旧写法）会把船放到更深处，实测 89° 会算出 d = 0.0175R（船在球内）。
        val distanceAu =
            centerDistanceM?.let { it / METERS_PER_AU }
                ?: (radiusAu / sin(Math.toRadians(halfAngleDeg)))
        // 船位 = 球心 + 子点方向 × 距心。子点方向缺省取局部 −Z（旧行为，逐位不变）。
        val anchor = subPointDirection?.normalized() ?: DoubleVec3(0.0, 0.0, -1.0)
        // `sun phase` 覆盖仰角时的天顶跟着落点走：取证开关要的是"脚下这一点正午",
        // 不是"局部 −Z 那一点正午"（撒哈拉上两者相差 90° 以上，实测太阳落到地平线下）。
        landingSunZenithBody = anchor
        val ship =
            SystemCruiseState(
                xAu = centerLocal.x + anchor.x * distanceAu,
                yAu = centerLocal.y + anchor.y * distanceAu,
                zAu = centerLocal.z + anchor.z * distanceAu,
            )

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 行星 %s 近旁 %.1f°", planet.name, halfAngleDeg)
        space?.showSkyBodies(bodies)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        // 层级 = 在这个恒星系旁；缺了它 advanceSystemCruise 会整段跳过
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            // 调试摆位从超巡起步：强制退档对任何高于亚光速的档都生效（BUG-0017），
            // 这里用超巡只是为了让第一帧就能立刻触发 SURFACE-GATE。
            //
            // 贴地摆位（`land <高度>`）例外：超巡档的速度是一帧数公里，放好就冲进地下、
            // 被触地悬停压到 5 m，于是"离地 9 m"永远看不到 9 m（2026-11-17 实测）。
            // 贴地路径改用亚光速并当场归零前进速度，摆到哪就停在哪。
            session.setTier(if (centerDistanceM != null) ThrottleTier.SUBLIGHT else ThrottleTier.SUPERCRUISE)
            if (centerDistanceM != null) session.haltForwardSpeed()
            // 姿态必须是单位四元数：天球映射是 `P · A⁻¹`，A 为单位阵时
            // 天球 +前（= 行星方向）才会落在窗外正中。
            // 运行时指令可能在任意姿态下发出（转了一半再摆位），所以这里显式复位 ——
            // 编译期入口本来就从单位姿态起步，行为不变。
            session.resetShipAttitude(shipAttitude ?: FlightQuat.IDENTITY)
        }
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false

        val altitudeAu = distanceAu - radiusAu
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [调试行星近旁] ${system.id} 行星=${planet.name}(${planet.kind.label}) " +
                "半长轴=${"%.4f".format(planet.semiMajorAxisAu)}AU " +
                "半径=${"%.3f".format(planet.radiusEarth)}R⊕ " +
                "半角=${"%.2f".format(halfAngleDeg)}° 距心=${"%.6f".format(distanceAu)}AU " +
                "离表面=${"%.6f".format(altitudeAu)}AU " +
                "退超巡阈值=${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}°(半角) " +
                "星半角=${"%.2f".format(bodies.first().halfAngleDegrees)}° 档位=超巡",
        )
        return planet.name
    }

    /**
     * 调试：把飞船摆在**某颗行星表面上方指定高度**（`land <高度m> [行星下标]`）。
     *
     * ## 为什么不能直接复用 `planet`
     *
     * `planet <半角>` 的入参是**物理半角**，而贴地高度（9 m）在地球（R = 6371 km）上
     * 对应的半角是 `asin(R/(R+h)) ≈ 89.9999°`，超过 `planet` 的半角上限 89.9°。
     * 所以这里反解半角后走同一条 [installDebugPlanetAhead]，只换入参语义。
     *
     * 半角换算用**米**而不是 AU：`h = 9 m` 换算成 AU 是 ~6e-11，与 `R ≈ 0.09 AU`
     * 相加时会落在 double 的有效数字边缘；直接用米（同为 double）则 `R+h` 精确到亚毫米。
     *
     * @param altitudeM 离**最低带表面**的高度（米，> 0）
     * @param requestedPlanetIndex 行星下标；`null` = 地球（[SolarSystem.EARTH_INDEX]）
     * @return 摆到的行星名；摆不成（没有行星）时 `null`
     */
    private fun installDebugLand(
        altitudeM: Double,
        requestedPlanetIndex: Int?,
        requestedLatitudeDeg: Double? = null,
        requestedLongitudeDeg: Double? = null,
    ): String? {
        // `land` 是"重新摆位"：先归零上一个落点的降落状态（含取证悬停），
        // 否则下一帧 [SurfaceApproach] 的 HOVER 段会把船拽回悬停目标，表现为"land 了但离地高度没变"；
        // 停靠态还会把船锁在 5 m（BUG-0176）。
        resetLandingForDebugTeleport()
        val system = debugPlanetSystem()
        val planetIndex = requestedPlanetIndex ?: SolarSystem.EARTH_INDEX
        val planet = system.planets.getOrNull(planetIndex)
        if (planet == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试贴地] ${system.id} 没有行星，无法摆位")
            return null
        }
        // 记住这次入参：换地形生成途径后必须按同一组参数重摆一次，
        // 否则离地高度会按**旧途径**的地面算（实测切到 procedural 后离地 2 360 m，
        // T3 视距判据当场把画面退回 T2 —— A/B 两帧根本不是同一个渲染器）。
        lastLandRequest =
            LandRequest(
                altitudeM = altitudeM,
                planetIndex = requestedPlanetIndex,
                latitudeDeg = requestedLatitudeDeg,
                longitudeDeg = requestedLongitudeDeg,
            )
        val radiusM = PlanetLanding.profileOf(planet).surfaceRadiusM
        // 脚下那一点的方向（天体坐标，**外法线**）：由纬度 / 经度算出（`land` 的后两个参数，
        // 不给则用 [DEBUG_LAND_LATITUDE_DEG] / [DEBUG_LAND_LONGITUDE_DEG]），与
        // `EarthSkin.uvOf` 同一套经纬度约定（`+Z` 本初子午线、经度向东）。
        // 默认落点是**陆地**（撒哈拉）；改成 0°N 180°E 就回到太平洋深海盆地。
        // 与 `advanceTerrainBand` 里 `geometry.centerDirection`（实测是外法线，见该处注释）
        // 同一约定；写反会让高度按对跖点的地形算，差 1 km 量级。
        //
        // **`sun phase` 不动落点**（2026-11-17 晚改）：把船沿球面转过去会连带改变姿态
        // 与窗朝向（实测 `窗外·上` 从 0.02 变 0.81，窗口朝天），而太阳相位只需要改
        // 主星方向就够（见 [SurfaceSunPhase]）。落点保持不动，日面 / 夜面靠方向覆盖取。
        val latitudeDeg = requestedLatitudeDeg ?: DEBUG_LAND_LATITUDE_DEG
        val longitudeDeg = requestedLongitudeDeg ?: DEBUG_LAND_LONGITUDE_DEG
        val subPointDirection =
            EarthSkin.directionOfLatitudeLongitudeDeg(latitudeDeg, longitudeDeg)
        // 该点的**接触面**高度（米，相对平均球面）：有海的天体水下按海面 0 m。
        // 高度场是位置的纯函数（`TerrainHeightField`）×同一份 `terrainFieldOf`，
        // 所以这里算出来的地面与碰撞、T3 几何是同一个面（不是"平均球面"）。
        // 用 `contactHeightM` 而不是 `heightM`：`land 5 2 -20 -140`（太平洋深海盆地）
        // 要停在**水面上方 5 m**，不是把船摆到 −1 984 m 的海床上
        // （负责人 2026-11-20 口径："地形高 < 0 且天体有液态水时按 0 m 算"）。
        val terrainField = terrainFieldOf(planet)
        val groundHeightM = terrainField?.contactHeightM(subPointDirection) ?: 0.0
        // 原始地形高（米）：水下时它是海床深度。只为日志里能分辨"停在海面"与"停在海床"，
        // 标签沿用 `地形高`（历史排查脚本与文档都按这个名字读，含义没有变：raw height）。
        val terrainHeightM = terrainField?.heightM(subPointDirection) ?: 0.0
        // 船心距天体中心 = 平均球面半径 + 接触面高度 + 要求的离地高度。
        // 少了这一项，`land 9` 在 1,130 m 深的盆地里等于"离地 1,139 m" ——
        // T3 视距判据（当前 100 km 上限）会正确拒绝接管，画面退回 T2，看起来像"地形没画出来"。
        val centerDistanceM = radiusM + groundHeightM + altitudeM
        if (!(centerDistanceM > radiusM * 0.5)) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试贴地] 距心非法（${centerDistanceM}m），拒绝摆位")
            return null
        }
        // 半角只用于日志与回读（船在平均球面以下时 asin 的自变量会 > 1，夹住即可）
        val halfAngleDeg = Math.toDegrees(asin((radiusM / centerDistanceM).coerceIn(0.0, 1.0)))
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [调试贴地] ${system.id} 行星=${planet.name} 半径=%.3f".format(radiusM / 1_000.0) +
                "km 接触面高=${"%.1f".format(groundHeightM)}m 地形高=${"%.1f".format(terrainHeightM)}m " +
                "离地=${"%.1f".format(altitudeM)}m " +
                "距心=${"%.1f".format(centerDistanceM)}m 反解半角=${"%.6f".format(halfAngleDeg)}° " +
                "太阳相位=${landingSunPhaseDeg?.let { "%.0f°".format(it) } ?: "真实几何"}",
        )
        // 姿态：让**当地天顶**落在 Stage +Y（地面在脚下、舷窗看地平线）。
        //
        // ## 方向为什么是 `+Y → 天顶`（2026-11-20 晚改正，BUG-0148 复现第 2 次）
        //
        // 推导（`FlightState.withShipAttitude`）：`R = Δ·A⁻¹`，`Δ = I` 时 `R = A⁻¹`。
        // 地形块与星空**都**按 `R` 摆（`TerrainSurfaceRig.placeTerrainRoot`），
        // 所以"当地天顶在 Stage 里朝哪儿" = `R·天顶 = A⁻¹·天顶`。
        // 要它等于 `+Y`，必须 `A·(+Y) = 天顶`，即 `aligning(from = +Y, to = 天顶)`。
        //
        // 写成 `aligning(天顶 → +Y)` 是它的**逆**：2026-11-20 实测 `上Stage=(0,−0.99,−0.13)`，
        // 地形被摆到眼睛上方、星空在下方，窗内只是一片"云状"天空（用户截图）。
        // 之前以为 `上Stage = A(天顶)`，实际是 `A⁻¹(天顶)` —— 差一个共轭就是上下颠倒。
        //
        // 判据不是"看起来对"，而是 `T3-DIAG 地法线Stage ≈ (0, 1, 0)`（该读数直接用 `R·天顶`，
        // 不经过 `enuToStage` 那条 ENU 复合链，避免读数本身也被怀疑）。
        val leveledAttitude = GroundSkyOrientation.leveledShipAttitude(subPointDirection)
        return installDebugPlanetAhead(
            halfAngleDeg,
            planetIndex,
            centerDistanceM = centerDistanceM,
            shipAttitude = leveledAttitude,
            subPointDirection = subPointDirection,
        )
    }

    /**
     * 调试：把飞船摆在**某颗卫星的近旁**（`moon <半角°> [卫星下标]`），并以超巡档起步。
     *
     * ## 为什么必须有一条独立入口
     *
     * "卫星可着陆"这句话的验证点是 T1 球面代理 / T2 曲壳带 / 触地刷回三条链路，
     * 而卫星离母行星只有 0.0026 AU —— 走产品飞行要跨过 1 AU 才能靠近月球，
     * 一轮验证要几十分钟。这里把船直接摆到 `d = R / sinθ` 处，
     * 之后每一帧仍走产品分支（与 [installDebugPlanetAhead] 完全相同的尾部）。
     *
     * ## 与行星入口的两处差别
     *
     * 1. 天体来自 `PlanetarySystem.moons`（太阳系目前只有月球），中心是"母行星中心 + 绕行偏移"；
     * 2. 首帧天体表必须用 [SystemSkyFromCruise] 摊（`SystemSkyLayout` 的显示约定里没有卫星），
     *    否则第一帧的锁定候选会少一颗。
     *
     * @param halfAngleDegrees 期望的**物理**半角（度）
     * @param requestedMoonIndex 卫星下标；`null` = 第 0 颗
     * @return 摆到的卫星名；摆不成（没有卫星 / 下标越界）时 `null`
     */
    private fun installDebugMoonAhead(
        halfAngleDegrees: Double,
        requestedMoonIndex: Int?,
    ): String? {
        resetLandingForDebugTeleport()
        val system = solarSystemForDebugMoon()
        if (system.moons.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试卫星近旁] ${system.id} 没有卫星")
            return null
        }
        val moonIndex = requestedMoonIndex ?: 0
        val moon = system.moons.getOrNull(moonIndex)
        if (moon == null) {
            Log.w(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: [调试卫星近旁] 卫星下标 $moonIndex 越界（本系卫星数=${system.moons.size}）",
            )
            return null
        }
        val centerDirection = Vec3.FORWARD
        val arrivalAu = SystemSkyLayout.arrivalDistanceAu(system)
        val center = SystemSkyFromCruise.moonCentersLocalAuDouble(system).getOrNull(moonIndex)
        if (center == null) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试卫星近旁] 月球没有可用位置（母行星缺失）")
            return null
        }
        val radiusAu = PlanetLanding.surfaceRadiusAuOf(system.id, moon)
        // 锚点方向（天体坐标，外法线）：船摆在月球局部 −Z 侧，球心→船 = −Z，
        // 与 `advanceTerrainBand` 的 `geometry.centerDirection`（外法线）同一约定。
        // 半角只决定"离地高度"，但月球 −Z 侧实测是 571.7 m 深的盆地 —— 不补偿地形高度，
        // 船停在平均球面以上、离实际地表 637.9 m，超过 T3 视距判据（月球上只允许离地 ≤ ~320 m），
        // 地形永远不接管、星空朝向也不切换（`installDebugLand` 对行星有同款补偿，这里补卫星）。
        val anchorDirection = DoubleVec3(0.0, 0.0, -1.0)
        // 卫星一律无液态水（`climate = AIRLESS`），接触面高度 == 地形高度；用同一个入口
        // 是为了将来有冰下海 / 液态甲烷湖的卫星不必再改这条路径。
        val groundHeightM = terrainFieldOf(system.id, moon).contactHeightM(anchorDirection)
        val halfAngleRad = Math.toRadians(halfAngleDegrees)
        val altitudeM = radiusAu * METERS_PER_AU * (1.0 / Math.sin(halfAngleRad) - 1.0)
        val distanceAu = radiusAu + (groundHeightM + altitudeM) / METERS_PER_AU
        val ship =
            SystemCruiseState(
                xAu = center.x,
                yAu = center.y,
                zAu = center.z - distanceAu,
            )
        // 首帧天体表：卫星只能由超巡摊开函数产出（`SystemSkyLayout` 不含卫星）
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, centerDirection)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试卫星近旁] ${system.id} 没有可画的天体")
            return null
        }

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 卫星 %s 近旁 %.1f°", moon.name, halfAngleDegrees)
        space?.showSkyBodies(bodies)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        // 摆位档位按"是不是已经在退出壳内"决定：
        // 壳内（≥ 72.5°）用亚光速 —— 超巡航速与推杆无关，摆到 80° 之后第一帧就会按巡航速度
        // 飞几百公里扎进球心（实测一帧 3–4 s 时扎进 1,700 km），撞停逻辑再把船刷到另一侧，
        // 玩家看到的不是"贴着月面"，而是"被弹到 2,000 km 外"。壳外仍用超巡，
        // 这样"远处飞进来 → 跨过退出壳被收回"那条真路径还能用同一条指令复现。
        val insideExitShell =
            Math.toRadians(halfAngleDegrees) >= SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            session.setTier(if (insideExitShell) ThrottleTier.SUBLIGHT else ThrottleTier.SUPERCRUISE)
            // 壳内（半角 ≥ 72.5°，会触地/贴地）与 `installDebugLand` 同一条水平化：
            // 用 `leveledShipAttitude`（唯一实现）把局部天顶（外法线 −Z）摆到 Stage +Y，
            // 让舷窗看地平线而不是天顶。
            // 壳外保持单位阵：月球（+Z 前向）落在窗外正中，看球面代理。
            session.resetShipAttitude(
                if (insideExitShell) {
                    GroundSkyOrientation.leveledShipAttitude(DoubleVec3(0.0, 0.0, -1.0))
                } else {
                    FlightQuat.IDENTITY
                },
            )
        }
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false

        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [调试卫星近旁] ${system.id} 卫星=${moon.name} 母行星=${moon.parentName} " +
                "轨道=${"%.5f".format(moon.orbitRadiusAu)}AU " +
                "半径=${"%.3f".format(moon.radiusEarth)}R⊕ " +
                "半角=${"%.2f".format(halfAngleDegrees)}° 距心=${"%.6f".format(distanceAu)}AU " +
                "接触面高=${"%.1f".format(groundHeightM)}m 离地=${"%.1f".format(altitudeM)}m " +
                "档位=" + if (insideExitShell) "亚光速" else "超巡",
        )
        return moon.name
    }

    /**
     * 调试卫星摆位用哪个行星系：**太阳系**（目前唯一带卫星数据的系统）。
     *
     * 不学 [debugPlanetSystem] 去搜生成系统：生成器不产卫星（卫星是观测数据层），
     * 搜 32 个只会白跑。将来生成器补上卫星后，把这里换成"优先当前所在系统"即可。
     */
    private fun solarSystemForDebugMoon(): PlanetarySystem =
        if (SolarSystem.SYSTEM.moons.isNotEmpty()) SolarSystem.SYSTEM else debugPlanetSystem()

    /**
     * 调试：把飞船摆在**主星表面**正前方并以超巡档起步
     * （[DEBUG_START_NEAR_STAR]，`surface` / `surface <米>` 指令）。
     *
     * ## 为什么要单独一个入口
     *
     * `installDebugStarAhead` 只挂天体层、不写系内船位，于是 `advanceSystemCruise`
     * 整段跳过，中心天体永远停在"到站 14°"的 `StarApproach` 摆位 ——
     * 复现不了"贴着恒星表面"那一帧（物理半角 ≈ 87°）。
     *
     * ## 船位怎么定
     *
     * 主星在系内局部坐标原点，船放在 `−Z`、距离 `R + 离地高度`：
     * 于是"船 → 星"正好是 +Z，恒星落在窗外正中。
     *
     * 无参调用给的是产品刷回临界高度（`SurfaceProximity.clearanceAu`），
     * 也就是"最严重的那一帧"；带参调用（`surface 5`）给的是**指定离地高度**，
     * 用于验收「恒星 / 中子星 / 白矮星能在 5 m 停靠」（P2-B7）。
     * 注意飞行模式的 100 m 地板仍会把低于地板的摆位刷回地板，
     * 要停在 5 m 必须先 `landing start` 进降落模式。
     *
     * @param altitudeM 指定的离地高度（米）；`null` = 用产品刷回临界高度
     */
    private fun installDebugStarNear(altitudeM: Double? = null) {
        resetLandingForDebugTeleport()
        // 当前行星系的中心**不是主序星**（黑洞 / 中子星 / 白矮星）时，就摆到"它"的表面：
        // 黑洞测试行星系（`bh`）里没有别的入口能把船放到事件视界 5 m（`P2-B11` 取证）。
        // 主序星那支保持原口径（随机抽一个主序星系）—— 那是 P2-B7 恒星停靠的验收床。
        val system =
            arrivedSystem?.takeIf { it.centerKind != SystemCenterKind.STAR }
                ?: debugCenterSystem(preferCompact = false)
        val centerDirection = Vec3.FORWARD
        val arrivalAu = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, arrivalAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试贴星面] ${system.id} 没有可画的天体")
            return
        }
        // 接触面半径（不是远场发光区）：黑洞 = 事件视界 `R_s`（`P2-B11`），
        // 恒星 = 光球半径。拿 `centerRadiusSolar` 直接当接触面会让黑洞停在 3 R_s 的虚空里。
        val radiusAu =
            PlanetLanding.centerSurfaceRadiusAuOf(system.centerKind, system.centerMassSolar)
                ?: (system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU)
        // 无参：与 `SURFACE-GATE` 同一个临界高度（产品会把船刷回的位置）；
        // 带参：指定离地高度（`surface 5`），用于 P2-B7 的"停靠 5 m"验收。
        val altitudeAu =
            altitudeM?.let { (it.coerceAtLeast(1.0)) / SurfaceProximity.METERS_PER_AU }
                ?: SurfaceProximity.clearanceAu(radiusAu)
        val distanceAu = radiusAu + altitudeAu
        val ship = SystemCruiseState(xAu = 0.0, yAu = 0.0, zAu = -distanceAu)

        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 贴 %s 星面", system.id)
        space?.showSkyBodies(bodies)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            session.setTier(ThrottleTier.SUPERCRUISE)
            // 与 `installDebugPlanetAhead` 同理：运行时指令可能从任意姿态发出
            session.resetShipAttitude(FlightQuat.IDENTITY)
        }
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false

        val halfAngleDeg =
            Math.toDegrees(asin((radiusAu / distanceAu).coerceIn(0.0, 1.0)))
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [调试贴星面] ${system.id} 半径=${"%.6f".format(radiusAu)}AU " +
                "离表面=${"%.6f".format(altitudeAu)}AU " +
                "物理半角=${"%.2f".format(halfAngleDeg)}° 档位=超巡",
        )
    }

    // ---------------------------------------------------------------------
    // 运行时调试通道：局域网指令 → 帧循环执行（见 `debug/command`）
    // ---------------------------------------------------------------------

    /**
     * 可调试包才启动局域网指令通道。
     *
     * 判据用 `ApplicationInfo.FLAG_DEBUGGABLE` 而不是 `BuildConfig.DEBUG`：
     * 本项目没开 `buildFeatures.buildConfig`，而这个 flag 是系统在安装期写下的，
     * 与"能不能装、能不能调试"严格一致。release 包连 `INTERNET` 权限都没有
     * （见 `app/src/debug/AndroidManifest.xml`），即便误调也起不来。
     *
     * 幂等：场景重建不会重复起线程。
     *
     * 失败**必须留日志**：宿主是在 Stage 切换里创建的，旧 Stage 的监听套接字可能还没释放，
     * `start()` 会失败一次。静默失败的表现是"回舱后所有调试指令都没有响应"，
     * 而那正是取证时唯一的下发通道（BUG-0187）。重试入口见 [drainDebugCommands]。
     */
    private fun startDebugCommandServerIfDebuggable() {
        if (debugCommandServer != null) return
        val debuggable =
            (appContext.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        val server = DebugCommandServer(debugCommandInbox)
        if (server.start()) {
            debugCommandServer = server
            if (debugServerBindFailures > 0) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "DEBUG-CMD: 指令通道在第 ${debugServerBindFailures + 1} 次尝试绑上",
                )
            }
            debugServerBindFailures = 0
            return
        }
        debugServerBindFailures++
        // 只在前 3 次与之后每 300 次（≈5 s）各打一行：这是每帧调用的路径，
        // 每次失败都打会复现 BUG-0183 那种"日志被冲掉"的形态。
        if (debugServerBindFailures <= 3 || debugServerBindFailures % 300 == 0) {
            Log.w(
                TAG_EDITOR_HOST,
                "DEBUG-CMD: 指令通道没绑上（第 ${debugServerBindFailures} 次，下一帧重试）",
            )
        }
    }

    /**
     * 帧循环入口：把排队中的指令一次执行完。
     *
     * 由组合根的帧循环**每帧**调用（[advanceFlight] 内部也调，顺序仍是最前面：
     * 指令改的是"这一帧的起始条件"，排在飞行推进之后会让摆位晚一帧生效）。
     *
     * ## 为什么必须是公开的、且在飞行会话之外也要调
     *
     * 曾经只有 [advanceFlight] 会调用它，而帧循环在 `editor.flight == null` 时直接 return。
     * 结果是**刚进场景、还没起飞**时所有调试指令永远排队（`pending` 只增不减），
     * `shot.py --hide-panels` 静默失效 —— 而"收起面板再截图"正是本项目取证的标准姿势。
     * 见 BUG-0094 / KB C60。现在组合根无条件每帧调一次。
     */
    fun drainDebugCommands() {
        // 每帧顺手补一次"通道没起来"：Stage 往返（出舱 → 回舱）时新宿主可能在旧 Stage 的
        // 监听套接字还没释放时就 init，`start()` 会失败一次。建宿主时只试一次 ⇒ 通道**永久死掉**，
        // 之后所有取证都发不出指令（BUG-0187）。这里重试是安全的：`start()` 幂等，
        // 起成功后 `debugCommandServer != null` 直接返回。
        startDebugCommandServerIfDebuggable()
        // `scene objects log` 的周期打印：与有没有指令无关，所以必须排在下一次早退之前。
        // 本方法每帧会被调两次（帧循环一次、advanceFlight 开头一次），到期判定在 tick 内部，
        // 不会重复打印。
        tickSceneObjectLog()
        val requests = debugCommandInbox.drain()
        if (requests.isEmpty()) return
        requests.forEach { request ->
            val result =
                try {
                    executeDebugCommand(request.command)
                } catch (t: Throwable) {
                    Log.w(
                        TAG_EDITOR_HOST,
                        "DEBUG-CMD: 执行「${request.command.describe()}」抛异常 -> " +
                            "${t.javaClass.simpleName}: ${t.message}",
                        t,
                    )
                    "失败：${t.javaClass.simpleName}: ${t.message}"
                }
            Log.i(TAG_EDITOR_HOST, "DEBUG-CMD: 执行「${request.command.describe()}」→ $result")
            // 回执：HTTP 线程正在等这一行（见 DebugCommandRequest）
            request.complete(result)
        }
    }

    /**
     * 执行一条指令（**只在帧循环线程**调用）。
     *
     * 分两级：**不依赖飞行会话**的（面板 / 平板可见性与导航）先处理，
     * 依赖飞行的走 [executeFlightDebugCommand]。这样"收起面板拍张图"在飞行会话
     * 还没建好时也能用，不必先发一条 `arrival`。
     *
     * @return 一行给人看的结果；失败时说清缺什么前置（例如"窗外还没有天体"）
     */
    private fun executeDebugCommand(command: DebugCommand): String =
        when (command) {
            is DebugCommand.SetHomePanelVisible -> setHomePanelVisible(command.visible)
            is DebugCommand.SetTabletVisible -> setTabletVisible(command.visible)
            is DebugCommand.SetHudVisible -> setHudPanelVisible(command.visible)
            is DebugCommand.SetHudExpanded -> setHudExpanded(command.expanded, "指令")
            is DebugCommand.SetHudAzimuth -> setHudAzimuth(command.degrees)
            is DebugCommand.SetHudElevation -> setHudElevation(command.degrees)
            is DebugCommand.SetHudPointerSource -> setHudPointerSource(command.source)
            is DebugCommand.SetHudRay ->
                setHudRay(command.azimuthDegrees, command.elevationDegrees)
            DebugCommand.HudToggle -> toggleHudPanel()
            DebugCommand.ReleaseHudGrab -> releaseHudGrab()
            DebugCommand.HudStatus -> "HUD · ${hudStatusLine()}"
            DebugCommand.LandingDiskStatus -> landingDiskStatusLine()
            is DebugCommand.CenterLandingDisk -> centerLandingDiskLine(command.centered)
            DebugCommand.LandingModeStatus -> landingModeStatusLine()
            DebugCommand.StartLanding -> startLandingLine()
            DebugCommand.CancelLanding -> cancelLandingLine()
            DebugCommand.TakeoffLanding -> takeoffLine()
            DebugCommand.EgressToSurface ->
                if (requestEgressToSurface("调试指令")) {
                    "egress：已受理，正在切到地表 Stage（遮罩跟载）"
                } else {
                    "egress：未受理 —— 需要先在 T3 贴地带（landing start 降到 5 m 后自动进入）"
                }
            DebugCommand.BoardShip -> "board：本指令由地表 Stage 执行（舱内无此状态）"
            DebugCommand.RouteStatus -> routeStatusLine()
            DebugCommand.RouteDraftStatus -> routeDraftStatusLine()
            is DebugCommand.AddRouteWaypoint -> addRouteWaypoint(command.query)
            is DebugCommand.RemoveRouteWaypoint -> removeRouteWaypoint(command.number - 1)
            DebugCommand.ClearRouteDraft -> clearRouteDraft()
            DebugCommand.StartDraftRoute -> startRouteFromDraft()
            DebugCommand.StopRoute -> stopRouteFromDraft()
            is DebugCommand.StartRoute -> {
                val line = startRouteLine(command.plan)
                publishRouteRunInfo()
                line
            }
            is DebugCommand.OpenTabletApp -> openTabletApp(command.app)
            is DebugCommand.ShowTabletPage -> showTabletPage(command.page)
            DebugCommand.TabletBack -> pressTabletBack()
            DebugCommand.TabletStop -> pressTabletStop()
            is DebugCommand.TabletAxis -> pushTabletAxis(command.axis, command.value)
            DebugCommand.TabletStatus -> tabletStatusLine()
            DebugCommand.NavStatus ->
                "NAV · ${navStatusLine()}\n${navPortalStatusLine()}"
            is DebugCommand.SetNavSphereRadius -> setNavSphereRadius(command.radiusM)
            is DebugCommand.SetNavTargetVisibleRange -> setNavTargetVisibleRange(command.halfAngleDegrees)
            is DebugCommand.SetNavTargetPreview -> setNavTargetPreview(command.active)
            is DebugCommand.SetNavPortalMirror -> setNavPortalMirror(command.enabled)
            is DebugCommand.SetCloudDomeVisible -> {
                cloudDomeVisible = command.visible
                if (!command.visible) {
                    space?.hideCloudDome()
                    space?.hideCloudPuffs()
                    // 空气透视层**不**跟着收：它在晴空处恒等（等于没画），
                    // 关掉云之后正是验证这条恒等性质的机位（`sky air` 单独开关）。
                }
                "sky cloud ${if (command.visible) "on" else "off"}（下一帧生效）"
            }
            is DebugCommand.SetCloudPuffsVisible -> {
                cloudPuffsVisible = command.visible
                if (!command.visible) space?.hideCloudPuffs()
                "sky puffs ${if (command.visible) "on" else "off"}（下一帧生效）"
            }
            is DebugCommand.SetAirDomeVisible -> {
                airDomeVisible = command.visible
                if (!command.visible) space?.hideAirDome()
                "sky air ${if (command.visible) "on" else "off"}（下一帧生效）"
            }
            is DebugCommand.SetNavLinesVisible -> setNavLinesVisible(command.visible)
            is DebugCommand.SetNavAnchorVisible -> setNavAnchorVisible(command.visible)
            is DebugCommand.PlaceNavAnchor -> placeNavAnchorInFront(command.forwardM)
            is DebugCommand.SetNavAnchorPosition ->
                setNavAnchorPosition(command.xM, command.yM, command.zM)
            is DebugCommand.SetNavAnchorRotation ->
                setNavAnchorRotation(command.azimuthDegrees, command.pitchDegrees, command.rollDegrees)
            DebugCommand.GrabNavAnchor -> grabNavAnchor()
            DebugCommand.ReleaseNavAnchor -> releaseNavAnchor()
            is DebugCommand.AimNavReticleAtPoint ->
                aimNavReticleAt(Vec3(command.xM, command.yM, command.zM))
            DebugCommand.AimNavReticleAtWindow -> aimNavReticleAtWindow()
            DebugCommand.FaceNavAnchorAtLargestWindow -> faceNavAnchorAtLargestWindow()
            DebugCommand.PortholeSideStatus -> portholeSideLine()
            DebugCommand.PortholeListStatus -> portholeListLine()
            is DebugCommand.PortholeMove ->
                portholeMoveLine(command.id, command.deltaXM, command.deltaYM)
            is DebugCommand.PortholeAttach -> portholeAttachLine(command.id, command.wallKind)
            is DebugCommand.PortholeDelete -> portholeDeleteLine(command.id)
            DebugCommand.PortholeUndo -> portholeUndoLine(redo = false)
            DebugCommand.PortholeRedo -> portholeUndoLine(redo = true)
            is DebugCommand.PortholeStack -> portholeStackLine(command.count)
            DebugCommand.PortholeSaveNow -> portholeSaveNowLine()
            DebugCommand.PortholeClearSave -> portholeClearSaveLine()
            DebugCommand.RoomScanStatusLine -> roomScanStatusLine()
            DebugCommand.RoomSurfacesLine -> roomSurfacesLine()
            DebugCommand.RoomScanRetry -> {
                retryRoomScan()
                "room retry：已请求重扫（${roomScanStatus.readout()}）"
            }
            DebugCommand.RoomScanUseDemo -> {
                useDemoRoom()
                "room demo：${roomScanStatus.readout()}"
            }
            is DebugCommand.PortholeSideProbe -> portholeSideLine(normalOffsetM = command.normalOffsetM)
            is DebugCommand.PortholeSideProbeAt ->
                portholeSideLine(absoluteProbeM = Vec3(command.xM, command.yM, command.zM))
            DebugCommand.StarMapStatus -> starMapHost.debugStatusLine(currentEyePositionM().toVector3())
            is DebugCommand.SetStarMapLayerVisible ->
                starMapHost.debugSetLayerVisible(command.layer, command.visible)
            is DebugCommand.PlaceStarMap ->
                starMapHost.debugMoveTo(Vector3(command.xM, command.yM, command.zM))
            is DebugCommand.SetStarMapViewRadius ->
                starMapHost.debugSetViewRadius(command.viewRadiusMpc)
            is DebugCommand.OrbitStarMap ->
                starMapHost.debugOrbitBy(command.deltaYawDegrees, command.deltaPitchDegrees)
            is DebugCommand.StarMapSearchQuery -> starMapSearchReport(command.query)
            is DebugCommand.LockStarMapTarget -> lockStarMapTargetByQuery(command.query)
            is DebugCommand.ToggleStarMapBookmark -> toggleStarMapBookmark(command.idOrPgc)
            is DebugCommand.StarMapNavStatus ->
                if (command.clearHistory) clearStarMapHistory() else starMapNavReport()
            is DebugCommand.SetGalaxyModelProbeVisible -> galaxyModelProbeLine(command.visible)
            is DebugCommand.ShiftGalaxyModelProbe ->
                galaxyModelProbeShiftLine(command.deltaYM, command.deltaZM)
            is DebugCommand.TuneGalaxyDiskShader ->
                galaxyDiskDiagnosticsLine(command.blend, command.debugMode)
            is DebugCommand.TunePlanetSurfaceProbe -> planetSurfaceProbeLine(command)
            is DebugCommand.ShowGalaxyDistanceChart ->
                galaxyDistanceChartLine(command.visible, command.distancesM)
            is DebugCommand.ShowDepthPrecisionChart ->
                depthPrecisionChartLine(
                    command.visible,
                    command.distanceM,
                    command.nearBehind,
                    command.hostInRoom,
                    command.separationM,
                )
            is DebugCommand.ShowMillimeterTier -> millimeterTierLine(command)
            is DebugCommand.ShowTerrainPinning -> terrainPinningLine(command)
            is DebugCommand.SetTerrainHorizon -> setTerrainHorizonLine(command)
            DebugCommand.ShowTerrainHorizon -> terrainHorizonLine()
            DebugCommand.RingStatus -> ringStatusLine()
            is DebugCommand.SetHorizonRingVisible -> setHorizonRingVisibleLine(command.visible)
            is DebugCommand.SetTabletTextScale -> setTabletTextScaleLine(command.scale)
            DebugCommand.ShowTabletTextScale -> tabletTextScaleLine()
            is DebugCommand.SetAppLanguage -> setAppLanguageLine(command.language)
            DebugCommand.ShowAppLanguage -> appLanguageLine()
            is DebugCommand.ApplyGraphicsPreset -> applyGraphicsPresetLine(command.preset)
            DebugCommand.ShowGraphicsPreset -> graphicsPresetLine()
            is DebugCommand.PlayGalaxyApproachDemo -> playGalaxyApproachDemoLine(command)
            DebugCommand.StopGalaxyApproachDemo -> stopGalaxyApproachDemoLine()
            is DebugCommand.PlayGalaxyDepartureDemo ->
                galaxyDepartureLine(command.galaxyId, command.speed, command.holdSeconds)
            DebugCommand.StopGalaxyDepartureDemo -> {
                stopGalaxyDepartureDemo()
                "GALAXY-DEPARTURE: 离别演示已停（模型已隐藏）"
            }
            DebugCommand.ShowGalaxyBoundaryStatus -> galaxyBoundaryLine(force = false)
            DebugCommand.CrossGalaxyBoundary -> {
                val line = galaxyBoundaryLine(force = true)
                // 与产品路径一致：越界后当场刷新天图（见 `advanceGalaxyBoundary` 的说明）。
                // 不补这一句，调试强制越界会遇到"离别在演、窗外还是母星系全景"。
                flight?.let { applySkyProfileOf(it, "盘外边界") }
                line
            }
            is DebugCommand.BakeGalaxySky -> bakeGalaxySkyLine(command.galaxyId)
            DebugCommand.ShowSkyFollowStatus -> skyFollowStatusLine()
            DebugCommand.ApplyProceduralSkyProbe -> applyProceduralSkyProbeLine()
            is DebugCommand.SkyBakeFail -> skyBakeFailLine(command.galaxyId)
            is DebugCommand.ForcePortholeSide -> forcePortholeSideLine(command.fromRoom)
            is DebugCommand.SetShearCurtainFlip -> setShearCurtainFlipLine(command.flipped)
            is DebugCommand.SetShearCurtainTier -> setShearCurtainTierLine(command.tier)
            DebugCommand.RenderTierStatus -> renderTierStatusLine()
            is DebugCommand.ForceWindowActivityTier -> forceWindowActivityTierLine(command.tier)
            DebugCommand.DropEyeTrustSample -> eyeTrustProbeLine(drop = true)
            DebugCommand.ClearEyeTrustDrop -> eyeTrustProbeLine(drop = false)
            DebugCommand.RenderGazeStatus -> renderGazeStatusLine()
            DebugCommand.RenderTiersStatus -> renderTierPump.describe() + " · " + drawnTierReading()
            is DebugCommand.SetRenderTiers -> setRenderTiersLine(command.enabled)
            is DebugCommand.SetGazePartition -> setGazePartitionLine(command.enabled)
            is DebugCommand.SetGazeHalfAngle -> setGazeHalfAngleLine(command.degrees)
            is DebugCommand.SetVirtualBodies -> setVirtualBodiesLine(command.enabled)
            DebugCommand.LightStatus -> systemLightStatusLine()
            is DebugCommand.SetSystemLightIntensity -> setSystemLightIntensityLine(command.intensity)
            is DebugCommand.SetSystemLightDirection ->
                setSystemLightDirectionLine(command.azimuthDegrees, command.elevationDegrees)
            DebugCommand.ResourceStatus -> ProcessResourceMonitor.describe()
            DebugCommand.SceneObjectsStatus -> sceneObjectsLine()
            is DebugCommand.SetSceneObjectLog ->
                setSceneObjectLogLine(command.enabled, command.intervalSeconds)
            DebugCommand.ResetResourcePeaks -> {
                ProcessResourceMonitor.resetPeaks()
                "RES: 已请求清零峰值与帧统计（下一个采样窗口生效）"
            }
            else -> executeFlightDebugCommand(command)
        }

    /**
     * 收起 / 恢复默认窗口容器（房间里那张 2D 首页面板）。
     *
     * ## 为什么必须传容器名
     *
     * 平台的 `minimizeWindowContainer()` **无参重载作用于"当前容器"**
     * （`DefaultSpatialNavigator` 的 `currentContainerId` 就是调用方所在的 Stage），
     * 所以在 Stage 里调它收的是 Stage 自己 —— 实测现象是"回 success、画面一点没变"。
     * 要收默认窗口只能走 `minimizeWindowContainer(name, className)`，
     * 名字由 [DefaultContainerName] 反射读出来（SDK 没有公开 getter）。
     *
     * ## 为什么用 minimize 而不是 close
     *
     * `close` 会把容器整个销毁，重开需要它的启动参数（本项目没存）；
     * `minimize` / `restore` 是一对可逆操作，而且不影响 Stage —— 调试截图要的正是
     * "只留 3D 场景，随时能恢复"。
     *
     * @param visible `true` = 恢复，`false` = 收起
     * @return 一行结果；平台拒绝或拿不到容器名时说清原因
     */
    private fun setHomePanelVisible(visible: Boolean): String {
        val navigator = windowNavigator
            ?: return "失败：还没拿到容器导航句柄（Stage 组合完成后才有）"
        val action = if (visible) "恢复" else "收起"
        val containerName = DefaultContainerName.resolve()
        val named =
            containerName?.let { name ->
                runCatching {
                        if (visible) navigator.restoreWindowContainer(name) else navigator.minimizeWindowContainer(name)
                    }
                    .onFailure {
                        Log.w(
                            TAG_EDITOR_HOST,
                            "DEBUG-CMD: [panel] 按名${action}失败 -> ${it.javaClass.simpleName}: ${it.message}",
                        )
                    }
                    .getOrDefault(false)
            } ?: false
        if (named) {
            Log.i(TAG_EDITOR_HOST, "DEBUG-CMD: [panel] 默认窗口「$containerName」已$action")
            return "默认窗口面板「$containerName」→ 已$action"
        }
        // 拿不到名字时退到无参重载：它收的是 Stage 自己，**不是**默认窗口，
        // 所以结果如实说清"可能没生效"，不要用 success 掩盖
        val fallback =
            runCatching {
                    if (visible) navigator.restoreWindowContainer() else navigator.minimizeWindowContainer()
                }
                .getOrDefault(false)
        val reason =
            if (containerName == null) "拿不到默认容器名" else "平台拒绝按名$action（可能已处于该状态）"
        return if (fallback) {
            "失败：$reason；已退回无参重载（作用于当前容器，通常不是默认面板）"
        } else {
            "失败：$reason，且无参重载也没被接受"
        }
    }

    /**
     * 召唤 / 收起 Stage 里的模拟平板。
     *
     * 收起 = 把背板搬到 [TABLET_PARKED_POSITION_M]（视野外），**不销毁实体**：
     * 面板实体是 `attachments` 按 key 管的，摘掉之后平台什么时候重建不可控；
     * 搬走是可逆的，也不会让面板 Compose 树重建（重建会丢滚动位置等临时状态）。
     *
     * @param visible `true` = 召唤到眼前，`false` = 收到视野外
     */
    private fun setTabletVisible(visible: Boolean): String {
        if (visible) {
            tabletParked = false
            showTabletTerminal()
            val attached = if (tabletBackplate == null) "背板还没挂上，挂上后补放" else "已摆到眼前"
            return "平板 → $attached（路线=${shell.route}）"
        }
        val backplate = tabletBackplate ?: return "失败：平板背板还没挂上（场景未就绪）"
        val moved =
            runCatching {
                    backplate.components[TransformComponent::class.java]?.setPosition(TABLET_PARKED_POSITION_M)
                }
                .isSuccess
        if (!moved) return "失败：平板背板没有 TransformComponent，搬不动"
        tabletParked = true
        // 清掉"还没落地"的摆位请求：否则下一帧会把它重新摆回眼前
        tabletRefreshPending = false
        tabletTerminalRequested = false
        Log.i(TAG_EDITOR_HOST, "DEBUG-CMD: [tablet] 平板已收到视野外 ${TABLET_PARKED_POSITION_M}")
        return "平板 → 已收到视野外（路线=${shell.route}）"
    }

    /**
     * 模拟点平板主屏上的应用图标 / 回主屏。
     *
     * 与真实点击走同一个 [TabletShellState] 入口，所以导航日志、页面重置规则一致。
     *
     * @param app 目标应用
     */
    private fun openTabletApp(app: TabletAppTarget): String {
        when (app) {
            TabletAppTarget.HOME -> shell.goHome()
            TabletAppTarget.FLIGHT -> shell.openFlight()
            TabletAppTarget.PORTHOLE -> shell.openPorthole()
            TabletAppTarget.NAVIGATION -> shell.openNavigation()
            TabletAppTarget.SETTINGS -> shell.openSettings()
            TabletAppTarget.HELP -> shell.openHelp()
        }
        return "平板 → ${shell.lastNavigation ?: app.name}（路线=${shell.route}）"
    }

    /**
     * 驾驶台"锁定"按钮：把**船头朝向的候选**锁下来（导航球不再自动锁定）。
     *
     * 与 [lockNavigationTarget] 的分工：那个是"列表里点了一行"，这个是"锁我正对着的东西"。
     * 两者都只写 [FlightSession] 的锁定状态，界面不持有任何目标。
     *
     * @return 一行给人看的结果（合成面板没有 toast，日志与返回值是唯一的反馈）
     */
    fun lockFlightTarget(): String {
        val session = flight ?: return "驾驶台：失败，飞行会话还没建好（场景未就绪）"
        val candidate = session.headingCandidate?.target
        if (candidate == null) {
            publishNavigationState(session)
            val result = "驾驶台：未锁定 —— 船头朝向没有可锁定目标"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        val locked = session.lockHeadingCandidate()
        publishNavigationState(session)
        val result =
            if (locked) {
                "驾驶台：已锁定 ${candidate.name}（${candidate.kind.label}）"
            } else {
                "驾驶台：未锁定 ${candidate.name} —— 相位=${session.warp.phase}（对齐 / 充能 / 跃迁中不能改目标）"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 导航页点一行：锁定该目标（与 HUD 读的是**同一份**锁定状态）。
     *
     * 界面只负责把行变成"目标对象"，锁定规则全在 [FlightSession.lockTarget]：
     * 对齐 / 充能 / 跃迁中会拒绝，这里把拒绝原因原样回给调用方（日志能判读）。
     *
     * @param target 要锁定的目标
     * @return 一行给人看的结果
     */
    fun lockNavigationTarget(target: WarpTarget): String {
        val session = flight ?: return "导航：失败，飞行会话还没建好（场景未就绪）"
        // 星图目标可能来自抽样目标表之外（3.8 万群只展开了 800 群）：
        // 锁定前把它的星系群按需展开进会话的目标表，否则抵达时查不到成员，
        // 会被当成"错过"清掉锁定（BUG-0107）
        registerChartGroupForLock(session, target)
        val locked = session.lockTarget(target)
        publishNavigationState(session)
        val result =
            if (locked) {
                "导航：已锁定 ${target.name}（${target.kind.label}）"
            } else {
                "导航：未锁定 ${target.name} —— 相位=${session.warp.phase}（对齐 / 充能 / 跃迁中不能改目标）"
            }
        Log.i(TAG_EDITOR_HOST, "$result 目标数=${session.systemBodyList().size}")
        return result
    }

    /**
     * 导航页解除锁定（下一次 [FlightSession.advanceBy] 会重新在瞄准锥里找目标）。
     *
     * @return 一行给人看的结果
     */
    fun clearNavigationTarget(): String {
        val session = flight ?: return "导航：失败，飞行会话还没建好（场景未就绪）"
        val cleared = session.clearWarpTarget()
        publishNavigationState(session)
        val result =
            if (cleared) "导航：已解除锁定" else "导航：没有可解除的锁定（相位=${session.warp.phase}）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `nav orbit`：对账**当前锁定天体**在行星系里的位置是否落在自己的轨道上。
     *
     * ## 为什么要交叉两条独立代码
     *
     * 位置来自 `SystemSkyFromCruise`（窗外画的那一份），轨道半径来自 `PlanetarySystem`
     * （轨道线画的那一份）。探针不重算方位角，只比较同一帧的两个产物 —— 重算就是在验自己。
     *
     * 质量相近的多星系统里位置按"以主星为圆心"摆（既定近似），此时只报跳过并说明原因
     * （负责人 2026-11-26：这种系统可以不画轨道）。
     *
     * @param session 飞行会话（提供当前锁定目标与系内船位）
     * @return 一行读数（同时写日志，便于 `adb logcat | findstr NAV-ORBIT` 抓取）
     */
    private fun lockedBodyOrbitLine(session: FlightSession): String {
        val system = arrivedSystem
            ?: return "NAV-ORBIT: 当前不在行星系里（没有可对账的轨道）"
        val locked = session.warp.target
            ?: return "NAV-ORBIT: 没有锁定的天体 —— 先用 `nav lock <下标>` 锁一颗"
        if (locked.parentId != null && locked.parentId != system.id) {
            return "NAV-ORBIT: 锁定的 ${locked.name} 不属于当前行星系 ${system.id}（先 `nav lock` 一颗本系天体）"
        }
        val probe = SystemBodyOrbitProbe.probeOf(
            system = system,
            bodyId = locked.id,
            shipPositionAu = systemCruise?.positionAuDouble(),
        ) ?: return "NAV-ORBIT: 行星系 ${system.id} 里找不到锁定目标 ${locked.name}（id=${locked.id}）"
        val line = probe.readout()
        // 偏离轨道是缺陷现场：用 warn 级别留在日志里，避免被后续 info 淹掉
        if (probe.verdict.isFailure) Log.w(TAG_EDITOR_HOST, line) else Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /**
     * `star seam`：对账**光球轮廓**与**日冕内缘**的视半径（近看那圈黑边的探针）。
     *
     * 读数来自 `StarLayer` 最近一次真实写进 ECS 的布局，不重算几何 ——
     * 重算就等于"验自己"（与 `nav orbit` 同一条纪律）。
     *
     * @return 一行读数（同时写日志，便于 `adb logcat | findstr STAR-SEAM` 抓取）
     */
    private fun starSeamLine(): String {
        val layer = space?.starSeamReport()
            ?: return "STAR-SEAM: 当前没有恒星星层（不在行星系 / 场景未就绪）"
        val line = "STAR-SEAM: $layer"
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    // ------------------------------------------------------------ 星图搜索 / 书签（缺口 #20）

    /**
     * 数字键盘按下一个键。
     *
     * @param digit 单个数字字符（`"0"`–`"9"`）；非数字 / 多位时忽略并回一行说明
     * @return 一行给人看的结果
     */
    fun appendStarMapQueryDigit(digit: String): String {
        val key = digit.trim()
        if (key.length != 1 || !key[0].isDigit()) {
            return "星图：忽略非数字按键「$digit」"
        }
        if (starMapQuery.length >= StarMapSearch.MAX_QUERY_DIGITS) {
            return "星图：查询最多 ${StarMapSearch.MAX_QUERY_DIGITS} 位（要换一段请先清空）"
        }
        starMapQuery += key
        starMapNotice = null
        return "星图查询 → $starMapQuery"
    }

    /**
     * 数字键盘退格。
     *
     * @return 一行给人看的结果
     */
    fun backspaceStarMapQuery(): String {
        if (starMapQuery.isEmpty()) return "星图：查询已经是空的"
        starMapQuery = starMapQuery.dropLast(1)
        starMapNotice = null
        return if (starMapQuery.isEmpty()) "星图：查询已清空" else "星图查询 → $starMapQuery"
    }

    /**
     * 清空查询（键盘上的「清空」键）。
     *
     * @return 一行给人看的结果
     */
    fun clearStarMapQuery(): String {
        if (starMapQuery.isEmpty()) return "星图：查询已经是空的"
        starMapQuery = ""
        starMapNotice = null
        return "星图：查询已清空"
    }

    /**
     * 收藏 / 取消收藏一个星图目标。
     *
     * 只接受本结构产生的三种 id 形态（见 [StarMapSearch.isValidId]）：存进一个解析不出的
     * 层级，下次启动就成了"书签自己消失了"。
     *
     * @param id 目标 id（`chart:group/<PGC>[/g0[/s<序号>]]`）
     * @return 一行给人看的结果
     */
    fun toggleStarMapBookmark(id: String): String {
        val targetId = StarMapSearch.normalizeIdOf(id)
        if (targetId == null || !StarMapSearch.isValidId(targetId)) {
            starMapNotice = "星图：不是可收藏的目标 id（$id）"
            return starMapNotice!!
        }
        val current = starMapBookmarks
        val wasBookmarked = current.contains(targetId)
        val next = if (wasBookmarked) current.remove(targetId) else current.add(targetId)
        if (next == current) {
            starMapNotice = "星图：书签没有变化（$targetId）"
            return starMapNotice!!
        }
        starMapBookmarks = next
        starMapNavStore.writeBookmarks(next)
        val label = StarMapSearch.labelOfId(targetId) ?: targetId
        val result =
            if (wasBookmarked) "星图：已取消收藏 $label" else "星图：已收藏 $label（共 ${next.size} 个）"
        starMapNotice = result
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 清空最近访问（书签不动）。
     *
     * @return 一行给人看的结果
     */
    fun clearStarMapHistory(): String {
        val current = starMapHistory
        if (current.isEmpty) {
            starMapNotice = "星图：最近访问已经是空的"
            return starMapNotice!!
        }
        starMapHistory = StarMapTargetList.empty(StarMapTargetList.HISTORY_CAPACITY)
        starMapNavStore.clearHistory()
        val result = "星图：已清空最近访问（${current.size} 条）"
        starMapNotice = result
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 星图点一行 = 定位并锁定（缺口 #20 的验收动作）。
     *
     * ## 为什么先补表再锁
     *
     * 星图上有 38 053 个群，而会话目标表只抽样展开了 800 个。搜到的群若不在表里，
     * 直接 `lockTarget` 会在抵达时查不到成员，被当成"错过"清掉（BUG-0107）。
     * [lockNavigationTarget] 内部已按需补表，所以这里只负责"id → 目标"。
     *
     * ## 记历史的时机
     *
     * **锁定成功之后**才记：锁被拒（对齐 / 充能 / 跃迁中）时若也记，最近访问会变成
     * "点过但没去过"的列表，玩家按它回不去。
     *
     * @param id 目标 id（点行时行里带的就是这个）
     * @return 一行给人看的结果
     */
    fun lockStarMapTarget(id: String): String {
        val catalog = starMapHost.catalog
        if (catalog == null) {
            val reason =
                if (starMapHost.catalogUnavailable) "星系群表载入失败" else "星系群表还在载入"
            val result = "星图：失败，$reason"
            starMapNotice = result
            return result
        }
        val virtualBodies = universeDataSettings.virtualBodiesEnabled
        val hit =
            StarMapSearch.hitOf(id, catalog, virtualBodies)
                ?: run {
                    val result = "星图：未找到 $id（星表里没有，或层级不在虚拟天体范围内）"
                    starMapNotice = result
                    return result
                }
        val result = lockNavigationTarget(hit.target)
        val lockedNow = flight?.warpTarget()?.id == hit.target.id
        if (lockedNow) recordStarMapHistory(hit.target.id)
        val text = if (lockedNow) "星图：已锁定 ${hit.label}" else result
        starMapNotice = text
        return text
    }

    /**
     * 把一次成功的星图锁定记进最近访问（同一目标只留一条，最近的在前）。
     *
     * @param id 目标 id（调用方保证是合法星图 id）
     */
    private fun recordStarMapHistory(id: String) {
        val current = starMapHistory
        val next = current.add(id)
        if (next == current) return
        starMapHistory = next
        starMapNavStore.writeHistory(next)
    }

    /**
     * 按查询串锁定（调试指令用）：先按 id 精确解析，再退到搜索的第一条。
     *
     * @param query 目标 id / PGC / 一段前缀
     * @return 一行给人看的结果
     */
    fun lockStarMapTargetByQuery(query: String): String {
        val catalog = starMapHost.catalog
        if (catalog == null) {
            val result =
                if (starMapHost.catalogUnavailable) "星图：失败，星系群表载入失败"
                else "星图：失败，星系群表还在载入"
            starMapNotice = result
            return result
        }
        val virtualBodies = universeDataSettings.virtualBodiesEnabled
        val byId = StarMapSearch.hitOf(query, catalog, virtualBodies)?.target?.id
        if (byId != null) return lockStarMapTarget(byId)
        val first =
            StarMapSearch.search(catalog, query, limit = 1, virtualBodies = virtualBodies)
                .firstOrNull()
        if (first == null) {
            val result = "星图：查询「$query」没有命中"
            starMapNotice = result
            return result
        }
        return lockStarMapTarget(first.target.id)
    }

    /**
     * 星图搜索的文本读数（`starmap search`）。
     *
     * 与平板列表读同一个纯函数（[starMapSearchRows]），所以命令里看到的顺序 / 距离 / ETA
     * 就是面板上那一屏的内容。
     *
     * @param query 查询串
     * @return 多行文本（每行 `rank id 名称 距离 · ETA`）
     */
    fun starMapSearchReport(query: String): String {
        val catalog = starMapHost.catalog
            ?: return "星图搜索「$query」：星系群表还没就绪（${ReadoutTexts.Chinese.starMapMessage(starMapHost.status)}）"
        val rows =
            starMapSearchRows(
                catalog = catalog,
                query = query.trim(),
                lockedId = navigationLockedTarget?.id,
                limit = StarMapSearch.DEFAULT_LIMIT,
                virtualBodies = universeDataSettings.virtualBodiesEnabled,
            )
        val header = "星图搜索「$query」命中 ${rows.size} 条"
        if (rows.isEmpty()) return "$header：无"
        val lines =
            rows.mapIndexed { index, row ->
                val lockMark = if (row.locked) " [已锁定]" else ""
                "${index + 1}. ${row.label} — ${row.detailText()}$lockMark (${row.id})"
            }
        Log.i(TAG_EDITOR_HOST, "$header：${rows.first().id} …")
        return (listOf(header) + lines).joinToString("\n")
    }

    /**
     * 书签 + 最近访问的文本读数（`starmap nav`）。
     *
     * @return 多行文本
     */
    fun starMapNavReport(): String {
        val catalog = starMapHost.catalog
        val lockedId = navigationLockedTarget?.id
        val virtualBodies = universeDataSettings.virtualBodiesEnabled
        val bookmarkRows = starMapListRows(catalog, starMapBookmarks.ids, lockedId, virtualBodies)
        val historyRows = starMapListRows(catalog, starMapHistory.ids, lockedId, virtualBodies)
        val lines = ArrayList<String>()
        lines += "星图书签 ${bookmarkRows.size}/${starMapBookmarks.capacity}："
        if (bookmarkRows.isEmpty()) lines += "  （空）" else bookmarkRows.forEach { lines += "  ★ ${it.label} — ${it.detailText()} (${it.id})" }
        lines += "星图最近访问 ${historyRows.size}/${starMapHistory.capacity}："
        if (historyRows.isEmpty()) lines += "  （空）" else historyRows.forEach { lines += "  · ${it.label} — ${it.detailText()} (${it.id})" }
        return lines.joinToString("\n")
    }


    /**
     * 模拟在舷窗应用里切页。
     *
     * 未打开舷窗应用时 `showPortholePage` 会自己忽略并记一条导航说明 ——
     * 这里把那条说明原样回给调用方，让脚本知道"发了但没生效"。
     *
     * @param page 目标页
     */
    private fun showTabletPage(page: PortholePage): String {
        shell.showPortholePage(page)
        return "平板 → ${shell.lastNavigation}（路线=${shell.route} 页=${shell.portholePage.title}）"
    }

    /**
     * 一条"目标名 → 匹配强度"的记录：数字越小越精确。
     *
     * @param target 命中的目标
     * @param rank 0 = id 精确、1 = 名称精确、2 = 名称前缀、3 = 名称子串、4 = id 子串
     */
    private data class TargetMatch(val target: WarpTarget, val rank: Int)

    /**
     * 按名称 / id 在**可导航目标**里查找（`target find` / `target lock` / `target angle` 共用）。
     *
     * ## 搜索范围
     *
     * 1. 本系天体：`FlightSession.systemBodyList()`（与平板导航页、`nav lock` 同一张表）；
     * 2. 星图目标：`warpTargetingOrBuild().targets`（与 `warp lock` / 星图点击同一张表）。
     *
     * 两张表按 id 去重（系内天体同时是跃迁目标是正常的，不该列两遍）。
     *
     * ## 匹配规则
     *
     * id 精确 / 名称精确 / 名称前缀 / 名称子串 / id 子串，按强度升序、同强度按名称排序。
     * 最多 [MAX_TARGET_MATCHES] 条 —— 查 `a` 这种单字母会命中几十个，全列出来没法读。
     *
     * @param query 用户输入（名称 / id / 一段）
     * @return 排好序的候选（可能为空）
     */
    private fun rankTargetMatches(query: String): List<TargetMatch> {
        // **名字优先于类型词**：具名脉冲星的中文名里就带"脉冲星"（`蟹状星云脉冲星`），
        // 先判类型会把一个精确的名字搜索变成"距离最近的中子星"（2026-11-30 实测：
        // `target lock 蟹状星云脉冲星` 锁到了船帆座脉冲星）。所以名字表非空就不再走类型检索。
        val byName = nameTargetMatches(query)
        if (byName.isNotEmpty()) return byName
        val kindFilter = SystemCenterProbe.filterOfQuery(query) ?: return emptyList()
        return typeTargetMatches(kindFilter)
    }

    /**
     * 当前可检索的目标池：本系天体 + 星图目标（按 id 去重）。
     *
     * 两张表按 id 去重：系内天体同时是跃迁目标是正常的，不该列两遍。
     */
    private fun queryTargetPool(): List<WarpTarget> {
        val session = flight ?: return emptyList()
        val pool = ArrayList<WarpTarget>()
        val seen = HashSet<String>()
        session.systemBodyList().forEach { if (seen.add(it.id)) pool += it }
        warpTargetingOrBuild()?.targets?.forEach { if (seen.add(it.id)) pool += it }
        return pool
    }

    /**
     * 按名称 / id / 别名匹配（不做类型检索）。
     *
     * 匹配强度：id 精确（0）→ 名称 / 别名精确（1）→ 名称前缀（2）→ 别名前缀 / 名称子串（3）
     * → id 子串（4）。同强度按名称排序，最多 [MAX_TARGET_MATCHES] 条。
     *
     * @param query 用户输入（名称 / id / 一段）
     */
    private fun nameTargetMatches(query: String): List<TargetMatch> {
        val needle = query.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return emptyList()
        return queryTargetPool()
            .mapNotNull { target ->
                val id = target.id.lowercase(Locale.US)
                val name = target.name.lowercase(Locale.US)
                // 具名致密天体（天鹅座 X-1 等）的中文名在 target.name 里，英文名 / 星表编号
                // 只在目录的别名表里 —— 不查别名，"target find Cygnus X-1" 会查不到。
                val aliases = CompactRemnantCatalog.aliasesOf(target.id)
                val rank =
                    when {
                        id == needle -> 0
                        name == needle -> 1
                        needle in aliases -> 1
                        name.startsWith(needle) -> 2
                        aliases.any { it.startsWith(needle) } -> 3
                        name.contains(needle) -> 3
                        id.contains(needle) -> 4
                        else -> return@mapNotNull null
                    }
                TargetMatch(target, rank)
            }
            .sortedWith(compareBy({ it.rank }, { it.target.name }))
            .take(MAX_TARGET_MATCHES)
    }

    /**
     * 按中心天体类型检索（`target find 黑洞` / `target lock 致密`）。
     *
     * 只看行星系（团 / 星系没有中心天体），按**距船由近到远**排。
     * 排名的语义与名字匹配不同，所以用"下标当 rank"：第 0 名就是最近的一个，
     * `target lock` 的"多条候选不猜"分支因此不会在这里生效（见 [targetLockLine]）。
     *
     * @param kindFilter 类型过滤（`SystemCenterProbe.filterOfQuery` 的产物）
     */
    private fun typeTargetMatches(kindFilter: SystemCenterProbe.CenterKindFilter): List<TargetMatch> =
        queryTargetPool()
            .asSequence()
            .filter { it.kind == WarpTargetKind.PLANETARY_SYSTEM }
            .filter { SystemCenterProbe.accepts(kindFilter, centerKindOfTarget(it)) }
            .sortedBy { it.distanceLightYears }
            .take(MAX_TYPE_MATCHES)
            .mapIndexed { index, target -> TargetMatch(target, index) }
            .toList()

    /**
     * 目标的中心天体类型：**先查具名目录，再问程序化探针**。
     *
     * 两条路必须都在：具名致密天体由手写来源认领，[SystemCenterProbe] 对它算出来的类型
     * 是另一套哈希结果，两者可能不一致；只看探针会让 `target find 黑洞` 漏掉
     * 天鹅座 X-1，甚至把它当成恒星。
     *
     * @param target 候选目标
     * @return 中心天体类型（适用于任何行星系 id）
     */
    private fun centerKindOfTarget(target: WarpTarget): SystemCenterKind =
        CompactRemnantCatalog.centerKindOf(target.id) ?: SystemCenterProbe.kindOf(target.id)

    /**
     * `target find <查询>`：列出候选，不改任何状态。
     *
     * @param query 名称 / id / 一段
     */
    private fun targetFindLine(query: String): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        val byName = nameTargetMatches(query)
        // 名字命中优先；名字没命中时才把查询当类型词（见 rankTargetMatches 的注释）。
        val kindFilter = if (byName.isEmpty()) SystemCenterProbe.filterOfQuery(query) else null
        val matches = if (kindFilter != null) typeTargetMatches(kindFilter) else byName
        val systemCount = session.systemBodyList().size
        val chartCount = warpTargetingOrBuild()?.targets?.size ?: 0
        if (kindFilter != null) {
            val kindLabel = SystemCenterProbe.labelOf(kindFilter)
            if (matches.isEmpty()) {
                return "未找到中心天体为「$kindLabel」的恒星系" +
                    "（本系天体=$systemCount 星图目标=$chartCount；类型检索只覆盖星图目标表里的恒星系）"
            }
            val lines = matches.joinToString("\n") { match ->
                val center = centerKindOfTarget(match.target)
                String.format(
                    Locale.US,
                    "  · %s（%s中心 · 距 %.3g ly · id=%s）",
                    match.target.name,
                    SystemCenterProbe.labelOf(center),
                    match.target.distanceLightYears,
                    match.target.id,
                )
            }
            return "按类型「$kindLabel」找到 ${matches.size} 个（星图目标=$chartCount，按距离由近到远，" +
                "最多列 $MAX_TYPE_MATCHES）：\n$lines\n锁定：`warp lock <id>`（或 `target lock $query` 取最近的）"
        }
        if (matches.isEmpty()) {
            return "未找到匹配「$query」的目标（本系天体=$systemCount 星图目标=$chartCount）"
        }
        val lines = matches.joinToString("\n") { match ->
            String.format(
                Locale.US,
                "  · %s（%s，id=%s）",
                match.target.name,
                match.target.kind.label,
                match.target.id,
            )
        }
        return "找到 ${matches.size} 个匹配（本系天体=$systemCount 星图目标=$chartCount，最多列 $MAX_TARGET_MATCHES）：\n$lines"
    }

    /**
     * `target lock <查询>`：按名称 / id 锁定，走与平板点击同一个 [lockNavigationTarget]。
     *
     * **多条候选且同样精确时不猜**：列出候选并要求更精确的查询。锁错天体之后
     * 画面上的差异很小（都是个光点），猜错的代价是"以为锁的是 A，其实飞到 B"。
     *
     * @param query 名称 / id / 一段
     */
    private fun targetLockLine(query: String): String {
        val byName = nameTargetMatches(query)
        // 名字命中优先；只有名字完全查不到时才当类型查询（`target lock 蟹状星云脉冲星`
        // 曾因名字里含"脉冲星"被当类型词，锁到了最近的船帆座脉冲星）。
        val kindFilter = if (byName.isEmpty()) SystemCenterProbe.filterOfQuery(query) else null
        if (kindFilter != null) {
            // 类型查询：**明确**按"距离最近的同类型恒星系"锁定，并在结果行里说清楚。
            // 这里不套"多条候选不猜"：按类型找本来就没有唯一解，玩家要的是"给我最近的那个"。
            val matches = typeTargetMatches(kindFilter)
            if (matches.isEmpty()) {
                return "失败：星图目标表里没有中心天体为「${SystemCenterProbe.labelOf(kindFilter)}」的恒星系" +
                    "（可用 `target find ${SystemCenterProbe.labelOf(kindFilter)}` 复核）"
            }
            val nearest = matches.first().target
            val locked = lockResolvedTarget(nearest)
            return "$locked\n（类型查询「${SystemCenterProbe.labelOf(kindFilter)}」按距离取最近；" +
                "共 ${matches.size} 个候选，`target find` 看全表）"
        }
        val matches = byName
        if (matches.isEmpty()) {
            // 目标表里没有（抽样外的星图群 / 只给了完整 id）时按 id 走星表解析 ——
            // 与 `warp lock` 同一条入口，否则「按 id 锁定」对抽样外的光点永远失败
            val direct = resolveTargetById(query)
                ?: return "失败：未找到匹配「$query」的目标（先发 `target find $query` 看看有哪些）"
            return lockResolvedTarget(direct)
        }
        val bestRank = matches.first().rank
        val best = matches.filter { it.rank == bestRank }
        if (best.size == 1 && bestRank <= 2) {
            return lockNavigationTarget(best.single().target)
        }
        if (matches.size == 1) {
            return lockNavigationTarget(matches.single().target)
        }
        val lines = matches.take(8).joinToString("\n") { match ->
            String.format(
                Locale.US,
                "  · %s（%s，id=%s）",
                match.target.name,
                match.target.kind.label,
                match.target.id,
            )
        }
        return "失败：「$query」命中 ${matches.size} 个候选，无法确定要锁哪一个；换更精确的名称或直接用 id：\n$lines"
    }

    /**
     * 按完整 id 解析一个目标（`target lock <id>` 的兜底入口）。
     *
     * 与 `warp lock` 用同一对解析器：先查已建好的目标表，再问星表
     * （[chartTargetById]，覆盖抽样外的星图群 / 群内成员）。两条都没有就返回 `null`。
     *
     * @param id 目标 id（如 `chart:group/5064336/g0/s0`）
     * @return 解析出的目标；解析不出来时 `null`
     */
    private fun resolveTargetById(id: String): WarpTarget? {
        val needle = id.trim()
        if (needle.isEmpty()) return null
        warpTargetingOrBuild()?.targetById(needle)?.let { return it }
        return chartTargetById(needle)
    }

    /**
     * 锁定一个已经解析好的目标（`target lock <id>` 兜底用）。
     *
     * 与 `warp lock` 分支同一套副作用：先补目标表（[registerChartGroupForLock]），
     * 再走与平板点击同一个 [lockNavigationTarget]。补表必须在前 ——
     * 锁一个表里没有的成员，下一帧的"朝目标跃迁"就找不到它。
     *
     * @param target 已解析出的目标
     * @return 一行给人看的结果
     */
    private fun lockResolvedTarget(target: WarpTarget): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        registerChartGroupForLock(session, target)
        return lockNavigationTarget(target)
    }

    /**
     * `target angle [名称|id]`：解算船头与目标的夹角。
     *
     * ## 三个读数
     *
     * - **夹角**：船头与"指向目标"方向的三维夹角（0° = 正对，180° = 背对）；
     * - **船体系方位 / 俯仰**：目标方向投到船体轴上（方位右正、抬头俯仰正），
     *   用来判断"该往哪边转"——夹角只说偏了多少，不说往哪偏；
     * - **距离**：星图目标用光年；本系天体用几何距离（km / AU）。
     *
     * @param query 名称 / id；`null` = 当前锁定的目标
     */
    private fun targetAngleLine(query: String?): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        val target =
            if (query.isNullOrBlank()) {
                session.warpTarget() ?: return "失败：当前没有锁定的目标（给个名称 / id，或先 `target lock <名称|id>`）"
            } else {
                val matches = rankTargetMatches(query)
                if (matches.isEmpty()) {
                    // 与 `target lock` 同一条兜底：完整 id 可以解算表外目标的角度
                    resolveTargetById(query)
                        ?: return "失败：未找到匹配「$query」的目标（先发 `target find $query` 看看有哪些）"
                } else if (matches.size > 1 && matches.count { it.rank == matches.first().rank } > 1) {
                    return "失败：「$query」命中多个候选，无法确定角度解算对象；换更精确的名称或 id"
                } else {
                    matches.first().target
                }
            }
        val attitude = session.state.value.shipAttitude
        val forwardSky = attitude.rotate(Vec3.FORWARD)
        val towardTargetSky = target.direction.normalized()
        val angle = SurfaceAttitude.angleBetweenDegrees(forwardSky.toDoubleVec3(), towardTargetSky.toDoubleVec3())
        if (angle.isNaN()) {
            return "失败：目标方向或船头退化，无法解算（目标=${target.name}）"
        }
        // 投到船体系：conjugate 把"天球方向"转成"船体坐标"（+X 右、+Y 上、−Z 前）
        val local = attitude.conjugate().rotate(towardTargetSky)
        val azimuth = Math.toDegrees(atan2(local.x.toDouble(), -local.z.toDouble()))
        val elevation = Math.toDegrees(asin(local.y.toDouble().coerceIn(-1.0, 1.0)))
        return String.format(
            Locale.US,
            "TARGET：%s（%s，id=%s）\n  夹角=%.2f°  船体系方位=%.2f°（右正）  俯仰=%.2f°（上正）  距离=%s",
            target.name,
            target.kind.label,
            target.id,
            angle,
            azimuth,
            elevation,
            targetDistanceText(target),
        )
    }

    /**
     * 目标距离的显示文本（`target angle` 用）。
     *
     * 优先用当前行星系里的**几何距离**（与 T3 地形同一个双精度链路，见 `surfaceBandGeometryOf`）：
     * 本系天体的 `distanceLightYears` 是 0 或极小值，按光年显示会舍成「0 ly」，
     * 看不出"还有 0.6 AU 还是 3 km"。几何拿不到时（目标在别的系、或本帧还没巡航数据）
     * 才退回光年读数。
     *
     * @param target 目标
     * @return 一行可读距离；两种来源都拿不到时返回说明文字
     */
    private fun targetDistanceText(target: WarpTarget): String {
        geometricDistanceText(target)?.let { return it }
        if (target.distanceLightYears > 0.0) return formatWarpDistance(target.distanceLightYears)
        return "—（距离未知）"
    }

    /**
     * 本系天体的几何距离文本（`target angle` 用）。
     *
     * @param target 目标
     * @return 形如 `1234.5 km（离地 5.0 m）`；目标不在本系窗外天体表里、或几何退化时返回 `null`
     */
    private fun geometricDistanceText(target: WarpTarget): String? {
        val system = cruiseSystem ?: return null
        val live = systemCruise ?: return null
        val body = arrivedBodies.firstOrNull { it.label == target.name } ?: return null
        val geometry = surfaceBands.geometryOf(body, live, system) ?: return null
        val distanceKm = geometry.distanceAu * SurfaceProximity.KM_PER_AU
        val aboveSurfaceM = (geometry.distanceAu - geometry.radiusAu) * METERS_PER_AU
        // 「离地」= 离平均球面 − 该点**接触面高**（与 `surface where` / T3-DIAG 同口径）。
        // 只报"离面"却在括号里写"离地"，在起伏地形上会差出一整个地形高：
        // 2026-11-23 实测停靠 `chart:group/1014/g0/s4 b` 时真离地 5.0 m，这里却写 1303.6 m
        // （= 地形高 1298.6 m + 5 m），看起来像"下降卡在 1.3 km"（BUG-0184）。
        // 只在贴地量级才去取地形场：`terrainFieldOf` 会为整颗行星建高度场，
        // 深空里的 `target angle` 没必要付这个成本（此时读数走 AU 分支，用不到离地）。
        val groundHeightM =
            if (aboveSurfaceM < NEAR_SURFACE_READOUT_M) {
                // 卫星 / 没有解析高度场时按 0 算，退化回"离面 = 离地"，不假装知道。
                geometry.planet?.let { planet ->
                    terrainFieldOf(planet)?.contactHeightM(geometry.outwardDirectionUnit)
                } ?: 0.0
            } else {
                0.0
            }
        val altitudeM = aboveSurfaceM - groundHeightM
        // 「离地」只在贴地量级才有意义（< 1000 km）；百 AU 之外写 1.4e13 m 只是噪声
        val nearSurface = aboveSurfaceM < NEAR_SURFACE_READOUT_M
        return when {
            distanceKm < 1_000_000.0 && nearSurface ->
                String.format(Locale.US, "%.1f km（离地 %.1f m）", distanceKm, altitudeM)
            distanceKm < 1_000_000.0 ->
                String.format(Locale.US, "%.1f km（%.6f AU）", distanceKm, geometry.distanceAu)
            else ->
                String.format(Locale.US, "%,.0f km（%.6f AU）", distanceKm, geometry.distanceAu)
        }
    }

    /**
     * 当前天体表面导航读数（`surface where` 与 `surface attitude` 的读回共用）。
     *
     * @property geometry 本帧物理半角最大的天体几何（含半径 / 距离 / 外法线）
     * @property enu 由外法线定的当地 ENU 基（与 `SurfaceFrame` 同一个 [SurfaceGeo.enuOf]）
     * @property altitudeM 离**平均球面**的高度（米，可为负；盆地 / 海面以下）
     * @property readout 航向 / 俯仰 / 翻滚
     */
    private data class SurfaceNavigationSnapshot(
        val geometry: SurfaceBandGeometry,
        val enu: SurfaceEnu,
        val altitudeM: Double,
        val readout: SurfaceAttitudeReadout,
    )

    /**
     * 采集天体表面导航读数。
     *
     * 需要三样东西同时成立，缺一样都返回 `null`（调用方给可操作的失败原因）：
     * 1. 有行星系与系内船位（`cruiseSystem` / `systemCruise`）；
     * 2. 窗外天体表里有可贴地天体（`widestSurfaceBandGeometryOf`）；
     * 3. 方向非退化（`SurfaceGeo.enuOf`）。
     *
     * 姿态换算链：`A`（船体 → **天体固定系**）→ [SurfaceAttitude.measure]（相对当地 ENU）。
     *
     * ## 为什么按"地形态"分两条（2026-11-22，BUG-0148 第 3 次复现）
     *
     * 同一个 `A` 在两种模式下指两个系：
     *
     * - **地形态**（T3 地形在画 / `land` / `surface attitude` / 摆平段写入）：`A` 是
     *   船体 → 天体固定系，`R = A⁻¹` 直接摆地形与太阳盘，**不能再套任何系内局部映射**；
     * - **飞行态**：`A` 是船体 → 天球，必须经 `SystemSkyFromCruise.localDirectionOf`
     *   换回天体固定系（那一步是「天球 → 系内局部（+Z 指向主星）」的逆）。
     *
     * 旧代码只有飞行态那一条。贴地时地形按 `R` 摆在天体固定系里，而读数又转了一次
     * 星向局部 —— 两处"互逆"只是互相抵消，实际写进 `R` 的姿态与地形差一整层：
     * 2026-11-22 模拟器实测摆平后 `地法线Stage=(-0.00,-0.69,-0.72)`，画面上下颠倒。
     */
    private fun currentSurfaceNavigationSnapshot(): SurfaceNavigationSnapshot? {
        val session = flight ?: return null
        val system = cruiseSystem ?: return null
        val live = systemCruise ?: return null
        val gravity = surfaceBands.widestGeometryOf(arrivedBodies, live, system) ?: return null
        val enu = SurfaceGeo.enuOf(gravity.outwardDirectionUnit) ?: return null
        val attitude = session.state.value.shipAttitude
        val groundMode = terrainSurfaceRigBodyLabel != null
        val forwardBody: DoubleVec3
        val rightBody: DoubleVec3
        if (groundMode) {
            forwardBody = attitude.rotate(Vec3.FORWARD).toDoubleVec3()
            rightBody = attitude.rotate(Vec3.RIGHT).toDoubleVec3()
        } else {
            val starDirection = cruiseStarDirection ?: Vec3.FORWARD
            forwardBody =
                SystemSkyFromCruise.localDirectionOf(attitude.rotate(Vec3.FORWARD), starDirection).toDoubleVec3()
            rightBody =
                SystemSkyFromCruise.localDirectionOf(attitude.rotate(Vec3.RIGHT), starDirection).toDoubleVec3()
        }
        val readout = SurfaceAttitude.measure(forwardBody, rightBody, enu)
        return SurfaceNavigationSnapshot(
            geometry = gravity,
            enu = enu,
            altitudeM = gravity.distanceAu * METERS_PER_AU - gravity.radiusAu * METERS_PER_AU,
            readout = readout,
        )
    }

    /**
     * `surface where`：读天体表面的经纬度 / 高度 / 航向 / 俯仰 / 翻滚。
     *
     * 不在表面带内也会回答（报"最近天体 + 半角"），否则测试者会分不清
     * "没有表面"与"指令坏了"。经纬度是**叙事坐标**：极轴 = 天体固定系 `+Y`、
     * 本初子午线 = `+Z`（见 `SurfaceGeo`），不是真实自转轴。
     */
    private fun surfaceWhereLine(): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        val snapshot = currentSurfaceNavigationSnapshot()
        if (snapshot == null) {
            return "失败：拿不到天体表面读数 —— 需要先在行星系内（`arrival` / `bh`）并有可见天体；" +
                "贴地请先 `land 9`"
        }
        val gravity = snapshot.geometry
        // 方向必须是**天体固定系的外法线**（球心 → 眼）：经纬度、地形高度、离地高度
        // 三处都用它。2026-11-19 之前这里用的是 `centerDirection`（天球系"眼 → 球心"），
        // 于是地形高度在**镜像点**上取，离地读数与碰撞刷的位置差几百米（BUG-0138）。
        val up = gravity.outwardDirectionUnit
        // 真实"离地"= 离平均球面的高度 − 该点地形高度。
        // `snapshot.altitudeM` 只有"离面"这一层语义（见 `SurfaceNavigationSnapshot`），
        // 早先把它当"离地"打印，于是 `land 6` 落进 −1668 m 的盆地时会读成 "离地 −1661.9 m"，
        // 看起来像"穿进地里 1.6 km"，实际离地是 6 m（2026-11-18 排查登陆穿模时踩到）。
        // 天体是卫星时没有解析高度场（`terrainFieldOf` 只收行星），此时地形高按 0 算，
        // 读数退化成"离面 = 离地"，不假装知道。
        // 有液态水海洋时地形高取**接触面**（水下按海面 0 m）：停在洋面上时
        // `离面 = 5 m` 必须读成"离地 5 m"，而不是"离海床 1 989 m"。
        val planet = SolarSystem.planetNamed(gravity.body.label)
        val groundHeightM = planet?.let { terrainFieldOf(it)?.contactHeightM(up) } ?: 0.0
        val altitudeAboveGroundM = snapshot.altitudeM - groundHeightM
        val latitude = SurfaceGeo.latitudeDegrees(up)
        val longitude = SurfaceGeo.longitudeDegrees(up)
        val longitudeText =
            if (SurfaceGeo.hasDefinedLongitude(up)) {
                String.format(Locale.US, "%.4f°", longitude)
            } else {
                "无定义（极点）"
            }
        val band =
            if (surfaceHandover.isActive) {
                "表面带=是"
            } else {
                "表面带=否（半角=${"%.2f".format(Locale.US, gravity.halfAngleDegrees)}°，用 `land <高度m>` 贴上去）"
            }
        return String.format(
            Locale.US,
            "SURFACE：天体=%s 纬度=%+.4f° 经度=%s 离地=%.1fm（离面=%.1fm，接触面高=%.1fm）%s 档位=%s 着陆=%s\n  %s",
            gravity.body.label,
            latitude,
            longitudeText,
            altitudeAboveGroundM,
            snapshot.altitudeM,
            groundHeightM,
            band,
            session.tier().name,
            if (landedLatched) "已着陆（${landedBodyLabel ?: "?"}）" else "未着陆",
            snapshot.readout.describe(),
        )
    }

    /**
     * `surface attitude <航向°> <俯仰°> [翻滚°]`：解算并执行天体表面姿态。
     *
     * ## 与 `turn` 的区别
     *
     * `turn` 是**相对**当前姿态转（船体局部轴），这条是**绝对**设定相对当地地平线的姿态。
     * 走的是同一条写入 `A` 的路径（[FlightSession.resetShipAttitude]），不动 `Δ`。
     *
     * ## 为什么执行后要读回
     *
     * 解算（`basisOf` → `toShipAttitude`）与读数（`localDirectionOf` → `measure`）是两条
     * 代码路径。读回那一行证明"执行后真的朝这里"，否则姿态链断开时只会看到
     * "指令成功但船没转"（模拟器上很难与渲染问题区分）。
     */
    private fun surfaceAttitudeLine(command: DebugCommand.SurfaceAttitudeCommand): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        val before = currentSurfaceNavigationSnapshot()
            ?: return "失败：不在天体表面带内（或拿不到当地坐标系）；先 `land 9` / `planet 89` 摆到表面"
        val basis = SurfaceAttitude.basisOf(
            headingDegrees = command.headingDegrees,
            pitchDegrees = command.pitchDegrees,
            rollDegrees = command.rollDegrees,
            enu = before.enu,
        )
        val attitude = SurfaceAttitude.toShipAttitude(basis)
            ?: return "失败：姿态解算退化（方向为零）"
        session.resetShipAttitude(attitude)
        val after = currentSurfaceNavigationSnapshot()
        val readback =
            after?.readout?.describe()
                ?: "（读回失败：姿态已写，但拿不到表面快照）"
        // 独立判据（不许自证）：`R·当地天顶` 必须落在 **+Y** 附近，偏角应等于俯仰 / 翻滚合成的倾斜。
        // 2026-11-22 之前这里没有这一项，`toShipAttitude` 多转一层也照样回 "指令成功"
        // （BUG-0148 第 3 次复现），所以读回必须带地面法线，否则测试者只能靠看画面。
        val groundNormal = session.state.value.skyRotation.rotate(before.enu.up.toVec3())
        val groundInclinatonDeg =
            Math.toDegrees(
                kotlin.math.acos(groundNormal.normalized().y.coerceIn(-1f, 1f).toDouble()),
            )
        return String.format(
            Locale.US,
            "表面姿态已执行：指令 航向=%.2f° 俯仰=%.2f° 翻滚=%.2f° → 读数 %s " +
                "地法线Stage=(%.2f,%.2f,%.2f) 与+Y夹=%.2f°（摆平必须是 +Y）",
            command.headingDegrees,
            command.pitchDegrees,
            command.rollDegrees,
            readback,
            groundNormal.x,
            groundNormal.y,
            groundNormal.z,
            groundInclinatonDeg,
        )
    }

    /** 模拟按平板的「返回」；已在主屏时说明"不再退"。 */
    private fun pressTabletBack(): String {
        val moved = shell.back()
        return "平板「返回」→ ${shell.lastNavigation}（路线=${shell.route}，真的退了一级=$moved）"
    }

    /**
     * 模拟按驾驶台的「全停」。
     *
     * 与 UI 同一个入口（[FlightControl.press]），所以"清输入 + 杆位收回零速点"这两件事
     * 都按产品规则执行，不会出现"调试能停、界面停不下来"的分叉。
     */
    private fun pressTabletStop(): String {
        val control = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        control.press(FlightOperation.STOP)
        return String.format(
            Locale.US,
            "平板「全停」已按下：杆位=%.2f 档位=%s 速度=%.1fkm/s",
            control.throttleLever(),
            control.tier().name,
            flight?.state?.value?.velocity?.magnitude() ?: 0f,
        )
    }

    /**
     * 模拟推平板上的轮盘 / 翻滚条。
     *
     * 轴值是**保持**的（真实轮盘松手由 UI 回中；调试要的是"按住不放"的效果），
     * 发 `tablet axis <轴> 0` 或 `tablet stop` 归零。
     *
     * @param axis 轴
     * @param value `-1..1`
     */
    private fun pushTabletAxis(axis: FlightAxis, value: Float): String {
        val control = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        control.setAxis(axis, value)
        return String.format(Locale.US, "平板轴 %s = %.2f", axis.name, value)
    }

    /** 打一行平板状态：层级 / 当前页 / 背板可见性 / 最近一次导航。 */
    private fun tabletStatusLine(): String {
        val backplate =
            when {
                tabletBackplate == null -> "未挂上"
                tabletParked -> "收到视野外"
                else -> "显示中"
            }
        return "平板 路线=${shell.route} 页=${shell.portholePage.title} 背板=$backplate " +
            "最近导航=${shell.lastNavigation ?: "无"}"
    }

    /**
     * 执行一条**依赖飞行会话**的指令。
     *
     * @return 一行给人看的结果
     */
    private fun executeFlightDebugCommand(command: DebugCommand): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        return when (command) {
            is DebugCommand.LockSystemBody -> {
                val bodies = session.systemBodyList()
                val target = bodies.getOrNull(command.bodyIndex)
                    ?: return "失败：星体下标 ${command.bodyIndex} 越界（本系星体数=${bodies.size}）"
                lockNavigationTarget(target)
            }
            DebugCommand.ProbeLockedBodyOrbit -> lockedBodyOrbitLine(session)
            DebugCommand.StarSeam -> starSeamLine()
            is DebugCommand.PlaceNearPlanet -> {
                val planetName = installDebugPlanetAhead(command.halfAngleDegrees, command.planetIndex)
                    ?: return "失败：这个调试系统里没有可摆的行星"
                String.format(
                    Locale.US,
                    "已摆位：行星近旁 半角=%.2f° 行星=%s 档位=%s",
                    command.halfAngleDegrees,
                    planetName,
                    session.tier().name,
                )
            }
            is DebugCommand.PlaceAtSurface -> {
                val planetName =
                    installDebugLand(
                        altitudeM = command.altitudeM,
                        requestedPlanetIndex = command.planetIndex,
                        requestedLatitudeDeg = command.latitudeDeg,
                        requestedLongitudeDeg = command.longitudeDeg,
                    ) ?: return "失败：这个调试系统里没有可摆的行星"
                String.format(
                    Locale.US,
                    "已摆位：行星表面上方 %.1f m 行星=%s 档位=%s 太阳相位=%s",
                    command.altitudeM,
                    planetName,
                    session.tier().name,
                    landingSunPhaseDeg?.let { "%.0f°".format(Locale.US, it) } ?: "真实几何",
                )
            }
            is DebugCommand.HoverSurface -> setDebugHover(command.altitudeM)
            is DebugCommand.SetSunPhase -> {
                landingSunPhaseDeg = command.phaseDegrees
                // 每帧的天体表都会过一遍 [SurfaceSunPhase]（见 `advanceSystemCruise` 里
                // `SystemSkyFromCruise.bodiesOf` 那一处），所以这里改完下一帧就生效，
                // 不需要重新摆位、也不动船体姿态。
                String.format(
                    Locale.US,
                    "太阳相位=%s（下一帧生效；用 T3-DIAG 的「太阳·地法线」复核，=sin(相位)）",
                    landingSunPhaseDeg?.let { "%.0f°".format(Locale.US, it) } ?: "真实几何",
                )
            }
            is DebugCommand.SetTerrainReliefDepth -> {
                val scale = command.scale
                if (scale == null) {
                    String.format(
                        Locale.US,
                        "surface relief 倍率=%.2f（0=关，1=标准；`surface relief <0-2>` 改它）",
                        DebugSwitches.terrainReliefDepthScale,
                    )
                } else {
                    DebugSwitches.terrainReliefDepthScale = scale.coerceIn(0f, 2f)
                    // 只重写一个端口：已上传的块下一帧就按新深度步进，不重建、不重新流式上传。
                    // 这是"同一机位扫深度"的前提（跨构建 A/B 会连机位一起换掉，见 BUG-0220）。
                    val written = terrainSurfaceRig?.applyReliefDepthScale() ?: 0
                    String.format(
                        Locale.US,
                        "surface relief 倍率=%.2f 已写槽位=%d（下一帧生效）%s",
                        DebugSwitches.terrainReliefDepthScale,
                        written,
                        if (terrainSurfaceRig == null) "；当前没有地形 rig（新块上传时自动带上）" else "",
                    )
                }
            }
            is DebugCommand.SetTerrainDetailTextureMix -> {
                val weight = command.weight
                if (weight == null) {
                    String.format(
                        Locale.US,
                        "surface texture 权重=%.2f（0=关，1=产品值；`surface texture <0-1>` 改它）",
                        DebugSwitches.terrainDetailTextureMix,
                    )
                } else {
                    DebugSwitches.terrainDetailTextureMix = weight.coerceIn(0f, 1f)
                    // 与 `surface relief` 同一条：只重写一个端口，已上传的块下一帧就换权重，
                    // 贴图与 UV 不动 ⇒ 同一机位上的 A/B 只差"贴图这一层"。
                    val written = terrainSurfaceRig?.applyDetailTextureMix() ?: 0
                    String.format(
                        Locale.US,
                        "surface texture 权重=%.2f 已写槽位=%d（下一帧生效）%s",
                        DebugSwitches.terrainDetailTextureMix,
                        written,
                        if (terrainSurfaceRig == null) "；当前没有地形 rig（新块上传时自动带上）" else "",
                    )
                }
            }
            is DebugCommand.SetTerrainDetailMacroStrength -> {
                val strength = command.strength
                if (strength == null) {
                    String.format(
                        Locale.US,
                        "surface macro 强度=%.2f（0=只剩细节层，0.55=产品值；`surface macro <0-1>` 改它）",
                        DebugSwitches.terrainMacroStrength,
                    )
                } else {
                    DebugSwitches.terrainMacroStrength = strength.coerceIn(0f, 1f)
                    // 与 `surface texture` 同一条：只重写一个端口，贴图与 UV 不动 ⇒
                    // 同一机位上的 A/B 只差"宏观层这一层"。
                    val written = terrainSurfaceRig?.applyDetailMacroStrength() ?: 0
                    String.format(
                        Locale.US,
                        "surface macro 强度=%.2f 已写槽位=%d（下一帧生效）%s",
                        DebugSwitches.terrainMacroStrength,
                        written,
                        if (terrainSurfaceRig == null) "；当前没有地形 rig（新块上传时自动带上）" else "",
                    )
                }
            }
            is DebugCommand.SetTerrainPath -> {
                val next = if (command.tiled) TerrainPath.TILED else TerrainPath.RING_BAND
                DebugSwitches.terrainPath = next
                // 槽位池按数量建好，换路径只能换一个 rig：清掉天体 label 让下一帧
                // 走"重建"分支（见 `ensureTerrainRig` 里的路径比对），这里不直接 dispose，
                // 免得在指令回调里拆掉正在被渲染帧读取的实体。
                terrainSurfaceRigBodyLabel = null
                terrainSurfaceRigSunDirection = null
                terrainTakeoverLatch.reset()
                String.format(
                    Locale.US,
                    "地形路径=%s（槽位=%d；下一帧重建整片地形，约 5 s 长满）%s",
                    next,
                    if (next == TerrainPath.TILED) {
                        TileBudget.SLOT_CAPACITY_TARGET
                    } else {
                        TerrainStreamer.DEFAULT_SLOT_CAPACITY
                    },
                    if (terrainSurfaceRig == null) "；当前没有地形 rig" else "",
                )
            }
            is DebugCommand.TerrainStatus -> {
                val tiled = terrainSurfaceRig?.tiledReadout()
                if (tiled != null) {
                    tiled
                } else {
                    val rig = terrainSurfaceRig
                    "地形路径=${DebugSwitches.terrainPath}" +
                        (rig?.let { "（环带读数：${it.describe()}）" } ?: "（还没有地形 rig）")
                }
            }
            is DebugCommand.SetCloudGpu -> {
                DebugSwitches.cloudGpu = command.enabled
                // 与地形路径不同：两份云都是世界级一份的实体，只切可见性 ⇒ 下一帧就生效。
                // GPU 版建件（网格 + 材质加载）在第一次 `showGpuCloudDome` 里付一次，量级几十毫秒。
                String.format(
                    Locale.US,
                    "云实现=%s（下一帧生效；两条不能同屏，CPU 版会被同帧隐藏）",
                    if (command.enabled) "GPU 片元体积步进" else "CPU 烘顶点色",
                )
            }
            is DebugCommand.SetCloudGpuDebug -> {
                DebugSwitches.cloudGpuDebugMode = command.mode
                String.format(
                    Locale.US,
                    "云调试档=%.0f（%s；只在 GPU 实现下有效）",
                    command.mode,
                    when (command.mode.toInt()) {
                        1 -> "纯品红：只要看到整片品红，说明材质进包并参与绘制"
                        2 -> "首层密度灰度"
                        3 -> "透射率灰度"
                        4 -> "相函数灰度"
                        else -> "正常出图"
                    },
                )
            }
            is DebugCommand.SetCloudCoverage -> {
                DebugSwitches.cloudCoverageOverride = command.coverage
                command.coverage?.let {
                    String.format(Locale.US, "云量覆盖=%.2f（调试用，顶替行星云量）", it)
                } ?: "云量覆盖已清除（回到行星云量）"
            }
            is DebugCommand.SetCloudEvolutionFreeze -> {
                DebugSwitches.cloudEvolutionFrozen = command.frozen
                DebugSwitches.cloudEvolutionFrozenSec = command.seconds
                when {
                    !command.frozen -> "云演化已恢复实时"
                    command.seconds != null ->
                        String.format(Locale.US, "云演化冻结在 %.1fs", command.seconds)
                    else -> "云演化冻结在当前时刻（A/B 取证用；`cloud freeze off` 恢复）"
                }
            }
            is DebugCommand.CloudStatus ->                String.format(
                    Locale.US,
                    "云实现=%s 调试档=%.0f（地形 / 云量读数在地表 Stage 发 `surface world`）",
                    if (DebugSwitches.cloudGpu) "GPU" else "CPU",
                    DebugSwitches.cloudGpuDebugMode,
                )
            is DebugCommand.SetTerrainRelief -> {
                activeTerrainReliefId = command.reliefId
                // 两处缓存必须一起清，否则"改了没效果"：
                // ① 高度场按 `途径 id + 天体名` 缓存（`terrainFieldCached`）——
                //    不清就继续用旧途径出来的山，画面上看不出任何变化；
                // ② T3 的块只在 `attach` 时读途径（反照率端口 `usesVertexAlbedo` 是每块写一次的常量），
                //    清掉天体签名让它下一帧重新 attach 一轮。
                terrainFieldsByPlanetName.clear()
                terrainSurfaceRigBodyLabel = null
                terrainSurfaceRigSunDirection = null
                // 换途径 = 全部块重建，所有权从"进"重新判
                terrainTakeoverLatch.reset()
                // 按同一组参数重摆：新途径在同一落点的地形高度可能差几公里，
                // 不重摆就不是"同一机位只变途径"（见 [LandRequest]）。
                val replanted =
                    lastLandRequest?.let {
                        installDebugLand(
                            altitudeM = it.altitudeM,
                            requestedPlanetIndex = it.planetIndex,
                            requestedLatitudeDeg = it.latitudeDeg,
                            requestedLongitudeDeg = it.longitudeDeg,
                        )
                    }
                String.format(
                    Locale.US,
                    "地形途径=%s（清空高度场缓存 + 重建全部块；生效天体=%s%s）",
                    command.reliefId,
                    DEBUG_TERRAIN_RELIEF_BODIES.joinToString("/"),
                    replanted?.let { "；已按同一落点重摆到 $it" } ?: "",
                )
            }
            is DebugCommand.PlaceNearMoon -> {
                val moonName = installDebugMoonAhead(command.halfAngleDegrees, command.moonIndex)
                    ?: return "失败：这个调试系统里没有可摆的卫星（下标越界？）"
                String.format(
                    Locale.US,
                    "已摆位：卫星近旁 半角=%.2f° 卫星=%s 档位=%s",
                    command.halfAngleDegrees,
                    moonName,
                    session.tier().name,
                )
            }
            is DebugCommand.PlaceNearCenterBody -> {
                installDebugStarAhead(command.distanceAu)
                String.format(Locale.US, "已摆位：中心天体正前方 %.5f AU", command.distanceAu)
            }
            is DebugCommand.PlaceAtCenterBodySurface -> {
                installDebugStarNear(command.altitudeM)
                String.format(
                    Locale.US,
                    "已摆位：中心天体表面 离地=%s",
                    command.altitudeM?.let { "%.1f m".format(it) } ?: "产品刷回临界高度",
                )
            }
            is DebugCommand.PlaceAtArrival -> {
                installDebugArrival(command.halfAngleDegrees)
                String.format(Locale.US, "已摆位：到站 主星半角=%.2f° 档位=%s", command.halfAngleDegrees, session.tier().name)
            }
            DebugCommand.ArriveBlackHoleTest -> {
                installDebugBlackHoleTest()
                String.format(
                    Locale.US,
                    "已跳转：黑洞测试行星系 %s 档位=%s",
                    BlackHoleTestSystem.SYSTEM.summary(),
                    session.tier().name,
                )
            }
            is DebugCommand.SetTier -> {
                session.setTier(command.tier)
                "档位 → ${session.tier().name}"
            }
            DebugCommand.ShipOpsStatus -> shipOpsStatusLine()
            is DebugCommand.ShipOpsTier -> shipOpsTierLine(command.tier)
            DebugCommand.ShipOpsAbort -> shipOpsAbortLine()
            is DebugCommand.LockTier -> {
                session.setTierControl(command.tier, TierControlMode.LOCKED)
                "档位锁死（1 类）→ ${session.tier().name}；只有控制指令能改，安全出口（贴地 / 抵达 / 逃逸锥）仍生效"
            }
            is DebugCommand.HoldTier -> {
                session.setTierControl(command.tier, TierControlMode.HOLD)
                "档位设定（2 类）→ ${session.tier().name}；系统状态可覆盖（靠近目标时自动降速降档）"
            }
            DebugCommand.ClearTierOverride -> {
                session.clearTierControl()
                "档位控制 → 自动（当前 ${session.tier().name}，下一帧起按杆位 / 速度判档）"
            }
            is DebugCommand.TargetFind -> targetFindLine(command.query)
            is DebugCommand.TargetLock -> targetLockLine(command.query)
            is DebugCommand.TargetAngle -> targetAngleLine(command.query)
            DebugCommand.SurfaceWhere -> surfaceWhereLine()
            is DebugCommand.SurfaceAttitudeCommand -> surfaceAttitudeLine(command)
            is DebugCommand.WarpLock -> {
                val targeting = warpTargetingOrBuild()
                    ?: return "失败：星图目标表还没建好（星表未就绪）"
                // 先查表；表里没有（抽样外的群）就按 id 直接问星表 —— 星图上每一个光点
                // 都必须能锁（BUG-0107：以前这里直接回"不在目标表里"，玩家锁不上远处的群）
                val target =
                    targeting.targetById(command.targetId)
                        ?: chartTargetById(command.targetId)
                        ?: return "失败：目标 id「${command.targetId}」既不在星图目标表里，" +
                            "也解析不出所属星系群（可试：${targeting.targets.take(3).joinToString(" / ") { "${it.id}=${it.kind.label}" }}）"
                registerChartGroupForLock(session, target)
                if (!session.lockTarget(target)) {
                    return "失败：现在不能锁定（相位=${telemetry.warpPhase.name}，或锁的就是它）"
                }
                publishNavigationState(session)
                "已锁定 ${target.name}（${target.kind.label}，id=${target.id}）"
            }
            is DebugCommand.SetThrottleLever -> {
                session.setThrottleLever(command.position)
                String.format(Locale.US, "杆位 → %.2f", session.throttleLever())
            }
            is DebugCommand.Turn -> {
                // 与飞行输入同一条数学路径：右乘在**船体局部**轴上，符号自然与操纵一致
                val delta =
                    FlightQuat.fromLocalEuler(
                        yawRadians = Math.toRadians(command.yawDegrees.toDouble()).toFloat(),
                        pitchRadians = Math.toRadians(command.pitchDegrees.toDouble()).toFloat(),
                        rollRadians = Math.toRadians(command.rollDegrees.toDouble()).toFloat(),
                    )
                session.resetShipAttitude(session.state.value.shipAttitude * delta)
                String.format(
                    Locale.US,
                    "姿态已转：偏航=%.1f° 俯仰=%.1f° 翻滚=%.1f°（船头=%s）",
                    command.yawDegrees,
                    command.pitchDegrees,
                    command.rollDegrees,
                    session.state.value.headingDirection().describe(),
                )
            }
            is DebugCommand.Face -> {
                faceDebugDirection(command.target, command.bodyIndex, command.viaWindow)
            }
            DebugCommand.Status -> debugStatusLine()
            is DebugCommand.SetTraceLog -> setTraceLogLine(command.action)
            is DebugCommand.SetTraceChannels -> setTraceChannelsLine(command.channels)
            DebugCommand.DiscAtlasStatus -> discAtlasStatusLine()
            // 面板 / 平板类的指令已在 `executeDebugCommand` 里分流，走不到这里
            else -> "失败：这条指令不属于飞行类，检查 executeDebugCommand 的分流"
        }
    }

    /**
     * 把飞船摆到**到站位置**并进入超巡（`arrival` 指令）。
     *
     * 与 `handleWarpExit` 的到站分支同一套写法：船位 `dockedAt(落点距)`、
     * 天体表来自 `SystemSkyLayout`（与轨道弧 offsets 同源）、档位超巡。
     * 差别只在"没有经历跃迁"，所以没有抵达记录与闪光。
     *
     * @param halfAngleDegrees 主星在主序星时的显示半角（度），产品到站值是 14°
     */
    private fun installDebugArrival(halfAngleDegrees: Double) {
        resetLandingForDebugTeleport()
        val system = debugCenterSystem(preferCompact = false)
        val centerDirection = Vec3.FORWARD
        val observerDistanceAu =
            SystemSkyLayout.arrivalDistanceAu(system, halfAngleDegrees.toFloat())
        val bodies = SystemSkyLayout.bodiesOf(system, centerDirection, observerDistanceAu)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [调试到站] ${system.id} 没有可画的天体")
            return
        }
        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline =
            String.format(Locale.US, "调试 · 到站 %s %.2f°", system.id, halfAngleDegrees)
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, observerDistanceAu))
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            session.setTier(ThrottleTier.SUPERCRUISE)
            session.resetShipAttitude(FlightQuat.IDENTITY)
        }
        val ship = SystemCruiseState.dockedAt(observerDistanceAu)
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = observerDistanceAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = ship,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            String.format(
                Locale.US,
                "EDITOR-HOST: [调试到站] %s 主星半角=%.2f° 落点距=%.5fAU 天体=%d 轨道线=%d 档位=超巡",
                system.id,
                bodies.first().halfAngleDegrees,
                observerDistanceAu,
                bodies.size,
                orbitRingRefresh.drawnRingCount,
            ),
        )
    }

    /**
     * 调试：直达**黑洞测试行星系**并进入超巡（`bh` 指令）。
     *
     * ## 与 [installDebugArrival] 的区别（为什么不用 [SystemSkyLayout.bodiesOf]）
     *
     * 到站布局 [SystemSkyLayout.bodiesOf] 把行星按"排序等分"摆到 1.6°–44° 的显示角距，
     * 且所有天体的角半径都用 `observerDistanceAu`（到**中心**的距离）反算。黑洞中心到站距
     * 只有 ~110 km（吸积盘内缘 ~26 km，要 14° 就得贴这么近），伴生天体在 0.5 / 2.0 AU 外，
     * 拿 110 km 当观测距会把它们算成 60° 的大圆盘 —— 完全失真。
     *
     * 所以这里直接用 [SystemSkyFromCruise.bodiesOf]（真实半长轴摆位 + 物理角径 `asin(R/d)`）：
     * 黑洞按物理角径 ~14° 画真球，中子星 / 白矮星按其真实 km 级半径在 0.5 / 2.0 AU 外自然成点。
     * 之后每一帧的 [advanceSystemCruise] 走的是同一条函数，首帧与巡航帧一致。
     *
     * 船位用 `SystemSkyLayout.arrivalDistanceAu`（按中心半径反解 14°），档位超巡，
     * 层级写 [BlackHoleTestSystem.ID] —— 与 [installDebugArrival] 的写层级口径一致。
     */
    private fun installDebugBlackHoleTest() {
        resetLandingForDebugTeleport()
        val system = BlackHoleTestSystem.SYSTEM
        val centerDirection = Vec3.FORWARD
        val observerDistanceAu = SystemSkyLayout.arrivalDistanceAu(system)
        val ship = SystemCruiseState.dockedAt(observerDistanceAu)
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, centerDirection)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: [黑洞测试] ${system.id} 没有可画的天体")
            return
        }
        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline = "调试 · 黑洞测试行星系（${system.summary()}）"
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, observerDistanceAu))
        flight?.let { session ->
            session.forceLocationForDebug(session.location.copy(systemId = system.id))
            session.setTier(ThrottleTier.SUPERCRUISE)
            session.resetShipAttitude(FlightQuat.IDENTITY)
        }
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = observerDistanceAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = ship,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            String.format(
                Locale.US,
                "EDITOR-HOST: [黑洞测试] %s 中心=%s 伴生=%s 落点距=%.5fAU 天体=%d 档位=超巡",
                system.id,
                system.centerKind.label,
                system.companions.joinToString("/") { "${it.kind.label}@${it.semiMajorAxisAu}AU" },
                observerDistanceAu,
                bodies.size,
            ),
        )
    }

    /**
     * 把船头对准一个**天球方向**（`face` 指令）。
     *
     * 姿态用 `aligning(FORWARD, 方向)`：`A · FORWARD = 方向` 时，
     * 该方向经 `R` 正好落在窗外正中（`R·c = Δ·(−Z)`，与 `initialShipAttitude` 同一条约定）。
     *
     * 注意"窗外正中"指**船头轴**在 Stage 里的方向（Stage 的 `−Z`），不是任何一扇窗：
     * 舷窗只是观察口，开在哪面墙上都不影响这条映射。
     *
     * @param target 对准什么
     * @param bodyIndex 仅 [FaceTarget.BODY] 用；`null` = 第一颗行星
     * @return 一行结果（失败时含缺什么前置）
     */
    private fun faceDebugDirection(target: FaceTarget, bodyIndex: Int?, viaWindow: Boolean = false): String {
        val session = flight ?: return "失败：飞行会话还没建好（场景未就绪）"
        // 对准的到底是哪一颗：回执里必须带上名字，不能只印 `BODY[2]`。
        // 2026-11-23 的教训：`body 2` 是金星（`arrivedBodies` 的 0 号是中心天体），
        // 而 `planet ... 2` 是地球 —— 两套下标基准，回执只印序号时，取证步骤对齐了错的天体，
        // 表现成"`face window` 没生效、偏 31°"，白查了一轮。
        var targetLabel: String? = null
        val direction =
            when (target) {
                FaceTarget.CENTER_BODY -> cruiseStarDirection ?: Vec3.FORWARD
                FaceTarget.BODY -> {
                    if (arrivedBodies.isEmpty()) {
                        return "失败：窗外还没有天体（先发 planet / star / arrival）"
                    }
                    val index = bodyIndex ?: 1
                    val body =
                        arrivedBodies.getOrNull(index)
                            ?: return "失败：天体下标 $index 越界（当前天体数=${arrivedBodies.size}）"
                    targetLabel = body.label
                    body.direction
                }
                FaceTarget.ESCAPE_AXIS -> {
                    // 与画出来的圈同源；没有圈时（不在干扰范围）退化为"背对主星"
                    lastEscapeAxisStageDirection
                        ?: cruiseStarDirection?.let { star -> Vec3(-star.x, -star.y, -star.z) }
                        ?: Vec3.FORWARD
                }
            }
        if (!viaWindow) {
            session.resetShipAttitude(FlightQuat.aligning(Vec3.FORWARD, direction))
            return String.format(
                Locale.US,
                "船头已对准 %s%s 天球方向=%s",
                targetLabel ?: target.name,
                bodyIndex?.let { "[$it]" } ?: "",
                direction.describe(),
            )
        }
        // `face window …`：让**窗外法线**对准目标，而不是船头。
        //
        // 姿态按 [FlightState.withShipAttitude] 的定义解（`R = Δ·A⁻¹`，`R` = 天球 → 舱室）：
        // 先把目标的天球方向换成它**当前**在舱室系里的方向 `b = R·b_sky`，
        // 再求 `q = aligning(b, 窗外)`，令 `R' = q·R`（于是 `R'·b_sky = 窗外`），
        // 最后反解 `A' = R'⁻¹·Δ` 交给唯一写入口 `resetShipAttitude`。
        //
        // 不能直接用 `arrivedBodies[i].direction` 当舱室系方向：那是**天球系**方向，
        // 天球已经被飞行姿态转过一次，直接用会解出一个"绕错轴"的姿态
        // （实测表现为夹角从 131° 变成 154°，怎么看都是反的）。
        val viewport =
            largestPortholeViewport()?.second
                ?: return "失败：现在没有舷窗（等房间扫描建出窗）"
        val outwardRaw =
            Vec3(
                (-viewport.normalAxis.x).toFloat(),
                (-viewport.normalAxis.y).toFloat(),
                (-viewport.normalAxis.z).toFloat(),
            )
        if (outwardRaw.lengthSquared() < 0.5f) return "失败：舷窗法线退化，未改姿态"
        val outward = outwardRaw.normalized()
        val state = session.state.value
        // 天球姿态必须读**舷窗实际生效**的那一份：`state.skyRotation` 少了地面天空覆盖与抖动，
        // 用它解出的姿态会偏几十度（实测 31°：圆面只在窗角露一条边）。
        val appliedRotation = space?.appliedSkyRotation() ?: state.skyRotation
        val skyDirection = direction.normalized()
        val bodyStage = appliedRotation.rotate(skyDirection).normalized()
        val alignWindow = FlightQuat.aligning(bodyStage, outward)
        val newSkyRotation = (alignWindow * appliedRotation).normalized()
        val newAttitude =
            (newSkyRotation.conjugate() * state.modelAttitude).normalized()
        session.resetShipAttitude(newAttitude)
        val predicted = newSkyRotation.rotate(skyDirection).normalized()
        val residualDeg =
            Math.toDegrees(
                acos(Vec3.dot(predicted, outward).toDouble().coerceIn(-1.0, 1.0)),
            )
        // 回执里的残差**只是解算式自检**：`predicted = q·R·b` 与 `outward` 同源，
        // 所以它永远接近 0，哪怕对齐的是另一颗天体、或渲染管线用的不是这份旋转。
        // 真正生效的读数要等天球层按新姿态摆过之后再取，由 [verifyPendingFaceAlignment] 打 `FACE-CHECK:` 行。
        targetLabel?.let {
            pendingFaceCheck =
                PendingFaceCheck(
                    label = it,
                    outward = outward,
                    rotationBeforeWrite = appliedRotation,
                    framesLeft = FACE_CHECK_MAX_WAIT_FRAMES,
                )
        }
        return String.format(
            Locale.US,
            "窗外法线已对准 %s%s：天球方向=%s 舱室方向=%s 窗外=%s 解算残差=%.2f°（姿态已写；" +
                "实际生效夹角见下一帧 FACE-CHECK 日志）",
            targetLabel ?: target.name,
            bodyIndex?.let { "[$it]" } ?: "",
            direction.describe(),
            bodyStage.describe(),
            outward.describe(),
            residualDeg,
        )
    }

    /**
     * `face window` 的**实际生效**校验（写入后的下一帧打一行日志）。
     *
     * ## 为什么回执里的残差不算验证
     *
     * 回执算的是 `q·R·b` 与 `窗外` 的夹角，而 `q` 就是「把 `R·b` 转到 `窗外`」的那个旋转 ——
     * 两者同源，恒等于 0.02°。它只能证明 `FlightQuat.aligning` 没写错，
     * **不能**证明"对齐的是想要的那颗天体"，也不能证明"渲染管线用的是同一份旋转"。
     *
     * 2026-11-23 的实测：`face window body 2` 回执残差 0.02°，而窗外那颗地球的
     * 实际夹角是 31.1° —— 原因是 `body 2` 是**金星**（`arrivedBodies` 的 0 号是中心天体，
     * 与 `planet` 指令的「行星下标」差 1），回执又只印 `BODY[2]` 不印名字。两次误判都由此而来。
     *
     * 所以这里改用**渲染用的那份方向**（[PortholeSpace.stageDirectionOfBody]）现算夹角，
     * 并把天体名一起打出来：判据从"解算式自洽"变成"画出来的方向真的落在窗外法线上"。
     */
    private fun verifyPendingFaceAlignment() {
        val pending = pendingFaceCheck ?: return
        val applied = space?.appliedSkyRotation() ?: return
        // 天球层还没按新姿态摆过 ⇒ 这一帧量到的仍是写入前的夹角，不能当结论
        val rotationApplied = !sameRotation(applied, pending.rotationBeforeWrite)
        if (!rotationApplied) {
            pending.framesLeft -= 1
            if (pending.framesLeft > 0) return
            pendingFaceCheck = null
            Log.w(
                TAG_EDITOR_HOST,
                "FACE-CHECK: 天体=${pending.label} 未生效（等了 $FACE_CHECK_MAX_WAIT_FRAMES 帧，" +
                    "天球旋转仍是写入前那份；姿态可能被别的写入者覆盖）",
            )
            return
        }
        pendingFaceCheck = null
        val live = space?.stageDirectionOfBody(pending.label) ?: return
        val outward = pending.outward
        val dot =
            (live.x * outward.x + live.y * outward.y + live.z * outward.z)
                .coerceIn(-1.0, 1.0)
        val angleDeg = Math.toDegrees(acos(dot))
        Log.i(
            TAG_EDITOR_HOST,
            "FACE-CHECK: 天体=${pending.label} 窗外法线实际夹角=${"%.2f".format(Locale.US, angleDeg)}°" +
                "（用的是渲染那份天球旋转与那份天体方向）",
        )
    }

    /**
     * 两个四元数是否表示**同一个姿态**（`q` 与 `−q` 是同一个旋转）。
     *
     * 阈值 1e-3 与 `PortholeSpace.closeEnoughQuat` 同一档思路：这里只判"天球层有没有换过姿态"，
     * 不需要逐位相等 —— 抖动量级是 0.1°–5°，取 1e-3（≈0.11° 的四元数分量）足够区分。
     */
    private fun sameRotation(a: FlightQuat, b: FlightQuat): Boolean {
        val direct =
            kotlin.math.abs(a.x - b.x) + kotlin.math.abs(a.y - b.y) +
                kotlin.math.abs(a.z - b.z) + kotlin.math.abs(a.w - b.w)
        if (direct < 1e-3f) return true
        val flipped =
            kotlin.math.abs(a.x + b.x) + kotlin.math.abs(a.y + b.y) +
                kotlin.math.abs(a.z + b.z) + kotlin.math.abs(a.w + b.w)
        return flipped < 1e-3f
    }

    /**
     * `status` 指令的一行输出。
     *
     * 只读：档位 / 速度 / 纵向速度 / 杆位 / 船头 / 世界速度 / 干扰 / 锥 / 船位 / 天体数 / 弧数。
     * 这些正是"窗外看到的东西对不对"的前置条件 —— 窗内观感截图命中率低（KB C20），
     * 大多数结论要靠这几个数交叉验证。
     *
     * `纵向` 是带符号的船头分量（正 = 前进、负 = 后退），与模长的 `速度` 并列打印：
     * 星尘流向由**速度方向**决定，只看模长无法区分"后退的星尘对不对"。
     *
     * 为什么要打印**船头与世界速度两个向量**：这两行是"标定物方位 → 飞行方向"这条耦合
     * 在运行时的直接证据。看 `船头` 与 `世界速度` 是否同向、以及改 `nav anchor rot` 之后
     * 两者是否一起转，就不必再靠截图像素差去猜飞船是不是真的转了向。
     */
    /**
     * `disc atlas`：T0 圆面图集每槽统计（只读）。
     *
     * 图集是在**第一次进行星系**时才建的，所以还没进过系时要说清"尚未建图"，
     * 而不是打一行空字符串让人以为统计坏了。
     */
    private fun discAtlasStatusLine(): String {
        val stats = lastDiscAtlasStats ?: return "圆面图集：尚未建图（还没进过行星系）"
        return "圆面图集 槽数=${stats.size} " + discAtlasStatsLine(stats)
    }

    /**
     * `log on|off|status|reset` 的执行端。
     *
     * 追踪通道是**全局**的（不随飞行会话重建），所以这条指令不依赖 `flight`，
     * 场景还没就绪时也能打开，用来抓"启动 → 场景装配"这一段。
     *
     * @param action 开 / 关 / 读状态 / 清计数
     * @return 一行回执（同时作为 `log status` 的读数）
     */
    private fun setTraceLogLine(action: TraceLogAction): String =
        when (action) {
            TraceLogAction.ON -> FlightTrace.setEnabled(true, "调试指令")
            TraceLogAction.OFF -> FlightTrace.setEnabled(false, "调试指令")
            TraceLogAction.RESET -> {
                FlightTrace.resetCounters()
                FlightTrace.statusLine()
            }
            TraceLogAction.STATUS -> FlightTrace.statusLine()
        }

    /**
     * `log all` / `log only <通道>`：设置通道掩码。
     *
     * 只改"输出哪些通道"，不改开关；通道没开时回执里会写明"掩码已记下，`log on` 后生效"。
     *
     * @param channels `null` = 全部；否则只输出这些（令牌已由解析器校验）
     */
    private fun setTraceChannelsLine(channels: Set<String>?): String {
        val mask = channels?.mapNotNull { token -> TraceChannel.entries.firstOrNull { it.label == token } }?.toSet()
        return FlightTrace.setChannels(mask, "调试指令")
    }

    private fun debugStatusLine(): String {
        val session = flight ?: return "飞行会话还没建好（场景未就绪）"
        val state = session.state.value
        val cruise = systemCruise
        val ship =
            if (cruise == null) {
                "船位=无（未进入系内超巡）"
            } else {
                String.format(
                    Locale.US,
                    "船位=(%.5f, %.5f, %.5f)AU 到主星=%.5fAU",
                    cruise.xAu,
                    cruise.yAu,
                    cruise.zAu,
                    cruise.distanceToStarAu(),
                )
            }
        val heading = state.headingDirection()
        val velocityWorld = state.worldVelocityKmPerSecond()
        // 纵向分量 = 沿**船头方向**的速度分量（`FlightVelocity.forwardKmPerSecond`，正 = 前进）。
        // 为什么必须打印：`速度` 是模长，前进 42.6 与后退 42.6 读数完全一样，
        // 而后退的星尘流向必须与前进相反 —— 只靠模长分不清"没生效"和"生效了"。
        val longitudinalKmPerSecond = state.velocity.forwardKmPerSecond
        return String.format(
            Locale.US,
            "档位=%s 速度=%.1fkm/s 纵向=%+.1fkm/s 杆位=%.2f 船头=(%.2f, %.2f, %.2f) " +
                "世界速度=(%.1f, %.1f, %.1f)km/s 干扰=%s 锥=%s %s 天体=%d 弧=%d 离地=%s 超巡=%s",
            session.tier().name,
            state.velocity.magnitude(),
            longitudinalKmPerSecond,
            session.throttleLever(),
            heading.x,
            heading.y,
            heading.z,
            velocityWorld.x,
            velocityWorld.y,
            velocityWorld.z,
            if (session.surfaceInterference) "是" else "否",
            if (session.escapeConeAligned) "是" else "否",
            ship,
            arrivedBodies.size,
            orbitRingRefresh.drawnRingCount,
            if (contactBodyLabel == null) "无" else "${contactBodyLabel}:${formatContactAltitude(contactAltitudeM)}",
            String.format(
                Locale.US,
                "%.0f…%.0fkm/s",
                session.supercruiseBand().min,
                session.supercruiseBand().max,
            ),
        )
    }

    /**
     * 行星 / 贴地调试摆位用哪个行星系：**太阳系**（真实观测值）。
     *
     * 2026-11-18 起不再从 `debug-planet-ahead-4` 前缀的程序化系统里挑：
     * 贴地 / 地形调试的测试体就是地球（真实 6371 km），星空方位与轨道线都要用太阳系真值，
     * 程序化系统里那颗超级地球（R ≈ 13 544 km）与真实地球对不上（见
     * `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md`）。
     */
    private fun debugPlanetSystem(): PlanetarySystem = SolarSystem.SYSTEM

    /**
     * 两个系内局部坐标之间的语义距离（AU）。
     *
     * `Vec3` 的分量是 `Float` 投影，所以差值与平方和在 `Double` 里算：
     * 行星半径可以小到 1e-6 AU，用 `Float` 相减会丢掉有效位。
     *
     * @param a 位置 A（AU，系内局部）
     * @param b 位置 B（AU，系内局部）
     * @return 距离（AU，≥ 0）
     */
    private fun distanceAuBetween(a: Vec3, b: Vec3): Double {
        val dx = (a.x - b.x).toDouble()
        val dy = (a.y - b.y).toDouble()
        val dz = (a.z - b.z).toDouble()
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * 船位到天体中心的距离（AU，**双精度**）。
     *
     * 与 [distanceAuBetween] 的区别只在精度：`Vec3` 是 Float，1 AU 处的 ULP 约 9 km，
     * 拿它算"离地 5 m"会得到随机的撞停高度。近域接触一律走这一条。
     *
     * @param cruise 船位（AU，Double）
     * @param centerAu 天体中心（AU，Double）
     */
    private fun distanceAuFrom(cruise: SystemCruiseState, centerAu: DoubleVec3): Double {
        val dx = cruise.xAu - centerAu.x
        val dy = cruise.yAu - centerAu.y
        val dz = cruise.zAu - centerAu.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * 行星的解析高度场：岩质给真实地形，**非岩质给平坦伪高度场**（`P2-B7`）。
     *
     * ## 非岩质为什么也要有场（2026-11-23）
     *
     * 设计口径（`landing-and-terrain.md` §11 #10 / #22，2026-11-21 拍板）是
     * **所有天体都可地表停靠**，接触面 = 气巨流体层顶（10 bar）/ 恒星光球 / 黑洞视界。
     * 而降落链（离地读数 / 落点判定 / 评估候选）只认 `TerrainHeightField`：
     * 早先这里对非岩质返回 `null`，结果气巨航点被 `TARGET_HAS_NO_TERRAIN` 拒绝（BUG-0172）。
     * 现在给一张**恒 0** 的场（[TerrainHeightField.flat]），接触面就是
     * `LandingVisualProfile.surfaceRadiusM`（气巨 / 冰巨 = 流体层顶 10 bar），落点恒 `READY`。
     *
     * 平坦场只参与碰撞与判定：T3 的入口（`advanceTerrainBand`）对非岩质直接退回 T2，
     * 不会拿它建地形网格；画面仍由 `GasGiantSurfacePainter` 的条带壳负责。
     *
     * 唯一真值仍是 `PlanetLanding`：`bodyScaleOf` 给种子与大气，`profileOf` 给最低带半径。
     * 岩质这里只加一个 `copy(radiusM = …)`，让高度场的振幅上限（`< 0.004 R`）落在
     * **与 T2 着色器同一个半径**上 —— 否则碰撞地形比画出来的大 2%，会出现"撞在画面之上"。
     *
     * @param planet 生成侧行星
     * @return 高度场实例（同名行星复用同一实例）；岩质按地形途径缓存，非岩质按平坦场缓存
     */
    private fun terrainFieldOf(planet: Planet): TerrainHeightField? {
        val profile = PlanetLanding.profileOf(planet)
        if (PlanetLanding.surfaceKindOf(planet) != PlanetSurfaceKind.ROCKY) {
            // 缓存键带途径 id：与岩质的地形场互不串用（同名行星不可能同时是两种，
            // 但途径前缀让日志 / 缓存排查时一眼看出这是平坦场）。
            return terrainFieldsByPlanetName.getOrPut("${FlatTerrainRelief.ID}/${planet.name}") {
                TerrainHeightField.flat(
                    bodySeed = PlanetLanding.bodyScaleOf(planet).seed,
                    surfaceRadiusM = profile.surfaceRadiusM,
                )
            }
        }
        return terrainFieldCached(
            cacheKey = planet.name,
            bodyName = planet.name,
            profile = profile,
            bodyScale = PlanetLanding.bodyScaleOf(planet),
        )
    }

    /**
     * 中心天体的解析高度场（`P2-B7`）：恒星 / 中子星 / 白矮星给**平坦伪高度场**。
     *
     * 与行星那条的差别只有"谁给半径"：行星走 `PlanetLanding.profileOf`，
     * 中心天体走 `PlanetLanding.centerProfileOf`（黑洞 = 事件视界 `R_s`，`P2-B11`）。
     *
     * 平坦场只参与接触 / 判定（离地读数、评估、5 m 停靠），不建 T3 网格：
     * 画面由 `PhotosphereSurfacePainter` / `blackhole/HorizonSurfacePainter` 的 T2 窗面负责
     * （`advanceTerrainBand` 对非岩质直接退回）。
     *
     * @param system 当前行星系（只读 id 派生种子）
     * @param surfaceRadiusM 接触面半径（米），必须与 `centerProfileOf` 的 `surfaceRadiusM` 同源
     * @return 高度场实例（同一行星系复用同一实例）
     */
    private fun centerTerrainFieldOf(
        system: PlanetarySystem,
        surfaceRadiusM: Double,
    ): TerrainHeightField {
        require(surfaceRadiusM > 0.0) { "中心天体接触面半径必须为正：$surfaceRadiusM" }
        return centerTerrainFieldsBySystem.getOrPut("${FlatTerrainRelief.ID}/${system.id}") {
            TerrainHeightField.flat(
                bodySeed = celestialBodySeedOf("${system.id}/center"),
                surfaceRadiusM = surfaceRadiusM,
            )
        }
    }

    /**
     * 卫星的解析高度场（卫星一律是固体，直接走岩质链）。
     *
     * 缓存 key 用 `<系统>/moon/<名>` 而不是卫星名：将来同名的卫星（"月球"这种通用名）
     * 出现在两个系统时不会串用彼此的地形。
     *
     * @param systemId 所属行星系 id（种子路径的第一段）
     * @param moon 卫星
     */
    private fun terrainFieldOf(systemId: String, moon: Moon): TerrainHeightField =
        terrainFieldCached(
            cacheKey = "$systemId/moon/${moon.name}",
            bodyName = moon.name,
            profile = PlanetLanding.profileOf(systemId, moon),
            bodyScale = PlanetLanding.bodyScaleOf(systemId, moon),
            // 卫星振幅比行星低一档（设计口径 0.5–3 km），且与 T2 着色器传同一个常量
            baseAmplitudeM = TerrainHeightField.MOON_BASE_AMPLITUDE_M,
        )

    /**
     * 这个天体该用哪条**地形生成途径**（`surface/TerrainRelief.kt`）。
     *
     * ## 判据只有一条：名字在 [DEBUG_TERRAIN_RELIEF_BODIES] 里
     *
     * 真实高程数据只有一份地球。给所有类地行星套上同一份 DEM，玩家会在十颗行星上
     * 看到同一片非洲 —— 与 `EarthSkinSuitability` 拒绝"只判类地"是同一条理由。
     *
     * ## 地貌（Gap #19）只包在程序化途径上
     *
     * 坑 / 谷 / 锥 / 丘是"按种子生成"的形状，只有程序化途径才该有。
     * 真实高程是观测事实，在上面叠一层按种子挖的陨石坑等于伪造数据，所以
     * `earth-dem` / `blend` 原样返回（见 [LandformTerrainRelief] 的类注释）。
     *
     * ## 真实数据的读取时机
     *
     * 只有途径标识需要真实数据时（[terrainReliefNeedsRealData]）才调 `EarthSkinLoader.load`，
     * 否则连 8 MB 资产都不读。加载器自己有缓存，重复调用不会重读。
     *
     * @param bodyName 天体显示名（`Planet.name` / `Moon.name`）
     * @param body 天体尺度：种子、半径、气候档与大气都要用
     *   （地貌配方按气候档挑，晶格尺度按半径换算）
     * @return 途径实例（永不为 `null`；缺数据时退回程序化）
     */
    private fun terrainReliefFor(bodyName: String, body: BodyScale): TerrainRelief {
        val id =
            if (bodyName in DEBUG_TERRAIN_RELIEF_BODIES) activeTerrainReliefId
            else ProceduralTerrainRelief.ID
        val skin = if (terrainReliefNeedsRealData(id)) EarthSkinLoader.load(appContext) else null
        val base = terrainReliefOf(id, body.seed, skin, body.radiusM)
        if (!DEBUG_TERRAIN_LANDFORMS || base.id != ProceduralTerrainRelief.ID) return base
        return landformReliefOf(
            base = base,
            climate = body.climate,
            hasAtmosphere = body.hasAtmosphere,
            seed = body.seed,
            bodyRadiusM = body.radiusM,
        )
    }

    /**
     * 按 `cacheKey` 缓存一份高度场，并把它对齐到**最低带半径**。
     *
     * 对齐是必须的：`TerrainHeightField` 的振幅上限按 `< 0.004 R` 算，
     * 用参考半径而不用最低带半径会让碰撞地形比画出来的大 2%（"撞在画面之上"）。
     *
     * @param cacheKey 唯一键（行星名 / `<系统>/moon/<名>`）
     * @param bodyName 天体显示名（决定走哪条地形生成途径，见 [terrainReliefFor]）
     * @param profile 视觉档（提供最低带半径）
     * @param bodyScale 天体尺度（提供种子与大气）
     * @param baseAmplitudeM 地形基准振幅（米）。**必须与 T2 着色器同一个数**
     *   （`PlanetSurfaceView.painter` 的同名参数），否则"画出来的山"与"撞停用的山"不是同一座
     */
    private fun terrainFieldCached(
        cacheKey: String,
        bodyName: String,
        profile: LandingVisualProfile,
        bodyScale: BodyScale,
        baseAmplitudeM: Double = TerrainHeightField.BASE_AMPLITUDE_M,
    ): TerrainHeightField {
        val relief = terrainReliefFor(bodyName, bodyScale)
        // 途径必须进缓存键：否则切换途径后仍拿到旧地形，"改了没效果"的经典假象
        val key = "${relief.id}/$cacheKey"
        return terrainFieldsByPlanetName.getOrPut(key) {
            TerrainHeightField.forBody(
                body = bodyScale.copy(radiusM = profile.surfaceRadiusM),
                baseAmplitudeM = baseAmplitudeM,
                relief = relief,
            ).also { field ->
                // 一行就能分辨"换了途径"与"换了途径但没生效"：日志里有途径 id、振幅、海平面
                Log.i(
                    TAG_EDITOR_HOST,
                    "EDITOR-HOST: [地形途径] $bodyName 途径=${relief.id}（${relief.label}）" +
                        " 振幅=${field.amplitudeM.toInt()}m 海平面覆盖=${field.seaLevel01Override}" +
                        " 真实高程=${field.usesRealElevation}",
                )
                logTerrainReliefSamples(bodyName, field)
                if (relief is LandformTerrainRelief) logLandformSurvey(bodyName, relief)
            }
        }
    }

    /**
     * 打一行**地貌巡测**：每种地貌的球面覆盖率 / 峰值 / 谷值 / 高差谱。
     *
     * ## 为什么要在现场打这一行
     *
     * "地貌开关打开了"与"这颗星真的长出坑 / 谷 / 锥 / 丘"是两件事：
     * 气候档判错（比如把有大气星判成 `CLOUDED`）、半径小到特征尺度被压没、
     * 或者 `landformReliefOf` 没接上，画面都只是"一片山"。
     * 巡测数字能直接分辨：覆盖率≈0 就是没长出来。
     *
     * 成本：每颗天体在**首次建高度场**时跑一次（2048 点 × 配方数），之后走缓存。
     *
     * @param bodyName 天体显示名（只用于日志）
     * @param relief 刚建好的地貌途径
     */
    private fun logLandformSurvey(bodyName: String, relief: LandformTerrainRelief) {
        val survey = relief.landformField.survey()
        if (survey.isEmpty()) return
        val text =
            survey.joinToString(" ") { item ->
                String.format(
                    Locale.US,
                    "%s(覆盖=%.1f%% 峰=%.3f 谷=%.3f 糙=%.4f)",
                    item.kind.title,
                    item.coverFraction * 100.0,
                    item.peakUnit,
                    item.troughUnit,
                    item.roughnessUnit,
                )
            }
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: [地貌巡测] $bodyName $text")
    }

    /**
     * 在三个**有真实答案的地点**采一遍高度（撒哈拉 / 太平洋 / 珠峰），打一行日志；
     * 途径有真实反照率时再打一行颜色。
     *
     * ## 为什么要这个
     *
     * "途径接上了"与"途径真的在决定地形"是两件事。只打途径 id 的话，
     * 一个把 `relief` 传错位置、或者 `heightPerAmplitude` 返回常数的实现，
     * 日志上完全正常，肉眼看地面也像"一片山"。
     *
     * 这三个点的真实值（`EarthSkin.elevationMetersAt`）是 +200 ~ +500 m / −4 000 m / +8 800 m：
     * - 程序化途径给出的是**与这三点无关**的数（±几公里，符号随机）；
     * - 真实高程途径必须复现"沙漠是陆、太平洋是海、珠峰最高"这条定性关系。
     *
     * 颜色那一行的判据同理（线性 RGB，两位小数）：
     * 撒哈拉 **R > B**（偏暖）、太平洋 **B > R**（偏蓝）、珠峰接近白色 —— 三条都对，
     * 才说明画色方拿到的是 `albedo_4096.png`，而不是程序化色板碰巧给出的颜色。
     *
     * 判据写在 `docs/changes/2026-11-20-terrain-relief-pigment.md` §4，不要凭印象读。
     *
     * @param bodyName 天体名（只用于日志）
     * @param field 刚建好的高度场
     */
    private fun logTerrainReliefSamples(bodyName: String, field: TerrainHeightField) {
        val samples =
            TERRAIN_PROBE_POINTS.joinToString(" ") { (name, latitudeDeg, longitudeDeg) ->
                val height = field.heightM(directionOf(latitudeDeg, longitudeDeg))
                "$name=${height.toInt()}m"
            }
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: [地形采样] $bodyName $samples")
        // 颜色探针只在"途径有真实反照率"时才有得打；程序化途径返回 false，这一行直接不出现
        val scratch = MutableLinearRgb()
        val colors =
            TERRAIN_PROBE_POINTS.mapNotNull { (name, latitudeDeg, longitudeDeg) ->
                val direction = directionOf(latitudeDeg, longitudeDeg)
                // 足迹取 10 km：与高程图一个纹素的量级，等价于"站远了看这一带整体是什么色"
                val written =
                    field.albedoInto(
                        direction.x,
                        direction.y,
                        direction.z,
                        ALBEDO_PROBE_FOOTPRINT_M,
                        scratch,
                    )
                if (!written) return@mapNotNull null
                "$name=(%.2f/%.2f/%.2f)".format(scratch.red, scratch.green, scratch.blue)
            }
        if (colors.isNotEmpty()) {
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: [地形颜色] $bodyName ${colors.joinToString(" ")}")
        }
    }

    /**
     * 经纬度（度）→ 天体坐标系单位方向。
     *
     * 与 `EarthSkin.uvOf` 同一套约定：极轴 `+Y`、本初子午线 `+Z`、向东为正
     * （`atan2(x, z)` 是经度）。两处若不一致，采样点会落到地球的另一面。
     *
     * @param latitudeDeg 纬度（度，北正）
     * @param longitudeDeg 经度（度，东正）
     */
    private fun directionOf(latitudeDeg: Double, longitudeDeg: Double): DoubleVec3 {
        val latitude = Math.toRadians(latitudeDeg)
        val longitude = Math.toRadians(longitudeDeg)
        val cosLatitude = kotlin.math.cos(latitude)
        return DoubleVec3(
            cosLatitude * kotlin.math.sin(longitude),
            kotlin.math.sin(latitude),
            cosLatitude * kotlin.math.cos(longitude),
        )
    }

    /**
     * 离最近天体表面的高度（AU）。
     *
     * 只用于日志读数 —— 退出超巡 / 升档锁的**判据**是半角
     * （见 `SurfaceProximity.shouldForceSublight`），因为高度门槛对不同尺寸的天体不等价。
     *
     * @param cruise 当前船位
     * @param system 行星系
     * @param centerRadiusAu 中心天体半径（AU）
     * @return 最近表面高度（AU）；穿入为负
     */
    private fun nearestSurfaceAltitudeAu(
        cruise: SystemCruiseState,
        system: PlanetarySystem,
        centerRadiusAu: Double,
    ): Double {
        var nearest =
            CelestialDepthCompression.surfaceAltitudeAu(cruise.distanceToStarAu(), centerRadiusAu)
        // 与 `surfaceBandGeometryOf` 同一口径：中心与船位都用双精度（float 投影在 0.1 AU 处
        // 已是数十米级误差，日志读数会跟着假）。
        SystemSkyFromCruise.planetCentersLocalAuDouble(system).forEachIndexed { index, center ->
            val planet = system.planets.getOrNull(index) ?: return@forEachIndexed
            val radiusAu = PlanetLanding.surfaceRadiusAuOf(planet)
            val dx = cruise.xAu - center.x
            val dy = cruise.yAu - center.y
            val dz = cruise.zAu - center.z
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            val altitude = CelestialDepthCompression.surfaceAltitudeAu(dist, radiusAu)
            if (altitude < nearest) nearest = altitude
        }
        // 卫星同样参与"最近表面"读数：贴月球时这一行必须报月面的高度
        SystemSkyFromCruise.moonsWithCentersLocalAu(system).forEach { (moon, center) ->
            val radiusAu = PlanetLanding.surfaceRadiusAuOf(system.id, moon)
            val dx = cruise.xAu - center.x
            val dy = cruise.yAu - center.y
            val dz = cruise.zAu - center.z
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            val altitude = CelestialDepthCompression.surfaceAltitudeAu(dist, radiusAu)
            if (altitude < nearest) nearest = altitude
        }
        return nearest
    }

    /**
     * 从固定前缀里找一个中心天体类型符合要求的系统（确定性的：同一个 id 永远同一个系统）。
     *
     * 试满 [DEBUG_STAR_SYSTEM_SEARCH_LIMIT] 个还找不到就退回第一个 ——
     * 极端情况下（生成器参数被改成让某一类占绝对多数）宁可看到"不对的类型"也不要崩。
     *
     * @param preferCompact true = 找黑洞 / 中子星，false = 找主序星
     */
    private fun debugCenterSystem(preferCompact: Boolean): PlanetarySystem {
        val prefix = if (preferCompact) DEBUG_COMPACT_SYSTEM_ID_PREFIX else DEBUG_STAR_SYSTEM_ID_PREFIX
        var fallback: PlanetarySystem? = null
        for (index in 0 until DEBUG_STAR_SYSTEM_SEARCH_LIMIT) {
            val candidate = ProceduralUniverse.planetarySystemOf("$prefix-$index")
            if (fallback == null) fallback = candidate
            val matches = (candidate.centerKind != SystemCenterKind.STAR) == preferCompact
            if (matches) return candidate
        }
        Log.w(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: 试了 $DEBUG_STAR_SYSTEM_SEARCH_LIMIT 个 id 都没抽到" +
                (if (preferCompact) "致密中心" else "主序星") + "，退回第一个",
        )
        return fallback ?: ProceduralUniverse.planetarySystemOf(prefix)
    }

    /** 找系统时最多试几个 id。32 个里抽不到目标类型的概率可以忽略。 */
    private val DEBUG_STAR_SYSTEM_SEARCH_LIMIT = 32

    /**
     * [DEBUG_SKY_BACKDROP_DEMO] 的发起延迟（秒）。
     *
     * 8 s：足够让场景、图层、资源池都稳定下来（星点网格建完约 0.5 s，星尘层要等飞行帧），
     * 又不至于让人以为"没生效"。太早上发起会和开场那批资源创建抢池子。
     */
    private val SKY_SWAP_DEMO_DELAY_SECONDS = 8f


    /**
     * 换星空贴图（4K ⇄ 8K 热切换）。
     *
     * 只换材质上的基色贴图：不重建实体、不重建 mesh、不重建星点层。
     * 还没建场景时会先存下来，等 `sync()` 建场景时直接用新图。
     *
     * ## 旧贴图要关
     *
     * GPU 贴图占 `com.pico.spatial.runtime` 的内存池（KB C30），不 `close()` 就一直是占着的。
     * 但同一张图还喂给场景穹顶，所以这里只把旧的**交出去**，由调用方在
     * 两个消费者都换完之后关闭。
     *
     * @param newTexture 新的银河带贴图
     * @return 被替换下来的旧贴图（调用方负责 `close()`）；没变化时为 `null`
     */
    fun replaceSkyTexture(newTexture: TextureResource): TextureResource? {
        val previous = texture
        texture = newTexture
        // 只有"母星系档"才把这张图绑到窗上。虚空档窗外是黑底、程序化档窗外是现场烘的天图：
        // 那两档下换画质只是**备好**全景（等回到银河系再用），不该把银河带贴回窗外 ——
        // 否则"在虚空 / 别的星系里调节画质"会悄悄改写最该保持的窗外内容，且没人能定位是哪一步。
        val bindsPhoto = appliedSkyProfile?.usesBakedPanorama ?: true
        if (bindsPhoto) space?.replaceSkyTexture(newTexture)
        return previous.takeIf { it !== newTexture }
    }

    /**
     * 请求一次**带遮挡**的天空背景切换：抬盖 0.12 s → 执行 [apply] → 揭盖 0.18 s。
     *
     * ## 为什么动作是回调而不是立刻执行
     *
     * "换底图"这一帧正是可能出现中间态的那一帧（材质从旧贴图指向新贴图，
     * 若同帧还有星点 / 深空层要换，玩家会看到天空内容突变）。所以执行时机必须交给
     * 盖满的那一帧 —— 也就是本类在 [advanceFlight] 里推进出来的 `swapNow`。
     *
     * ## 线程
     *
     * [apply] 在**主线程的帧循环**里执行（`withFrameNanos` 回调内），
     * 所以它可以安全地碰 ECS 与 Compose 状态。**不要**在回调里做解码 / IO。
     *
     * @param onAbandoned 切换**没有执行**时的清理（例如舞台在 0.3 s 窗口内被拆掉）：
     *   此时 [apply] 永远不会跑，调用方解码好的贴图必须有人关，否则白占一份池子（KB C30）
     * @param apply 盖满时执行的动作（换贴图、换星点源 …… 一起做完，别分帧）
     * @return true = 已受理，稍后执行；false = 上一次切换还没走完（**不排队**，
     *   调用方要么放弃本次、要么改为立即执行）
     */
    fun requestSkySwap(onAbandoned: (() -> Unit)? = null, apply: () -> Unit): Boolean {
        if (pendingSkySwap != null || skyBackdrop.isBusy) {
            Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换被拒（上一次还没走完）")
            return false
        }
        if (!skyBackdrop.request()) return false
        pendingSkySwap = PendingSkySwap(apply = apply, onAbandoned = onAbandoned)
        skySwapCount++
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换开始（第 $skySwapCount 次）")
        return true
    }

    /**
     * 推进背景切换（每帧一次，由 [advanceFlight] 调）。
     * 三件事各做一次：把不透明度写给闪光壳、在盖满的那一帧执行切换、资产超时时放弃。
     * 空闲时只有几次字段判断。
     *
     * @param deltaSeconds 本帧秒数（`0` 表示首帧，只会把壳写成透明）
     */
    private fun advanceSkyBackdrop(deltaSeconds: Float) {
        val pending = pendingSkySwap
        if (pending == null && !skyBackdrop.isBusy) return
        val tick = skyBackdrop.tick(deltaSeconds, assetsReady = pending != null)
        if (tick.swapNow) {
            pendingSkySwap = null
            runCatching { pending?.apply?.invoke() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换动作失败 -> ${it.message}") }
            Log.i(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: 背景切换已执行（盖满=${"%.2f".format(tick.coverOpacity)}）",
            )
        }
        if (tick.abandoned) {
            // 超时放弃：保留旧天空。绝不"换个黑屏"—— 旧内容永远比空更好
            val dropped = pendingSkySwap
            pendingSkySwap = null
            runCatching { dropped?.onAbandoned?.invoke() }
            Log.w(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: 背景切换放弃（等资产超过 ${WAIT_ASSETS_TIMEOUT_SECONDS}s，保留当前天空）",
            )
        }
        // 壳必须每帧对齐状态机：包括"取消 / 放弃 / 舞台重建"之后回到透明
        skyBackdropCoverOpacity = tick.coverOpacity
        pushSkyCoverOpacity()
        // 回到 Idle 的那一帧打一条：这是"壳确实降回透明"的唯一现场证据
        // （壳不可见时在画面上没有痕迹，截图上什么也看不出来）
        if (tick.phase == SkyBackdropPhase.IDLE && skyBackdropWasBusy) {
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 背景切换结束（闪光壳已揭开）")
        }
        skyBackdropWasBusy = skyBackdrop.isBusy
    }

    /**
     * 把"背景切换"与"逼近白闪"两个来源合成一次写入闪光壳。
     *
     * ## 为什么取 max 而不是相加
     *
     * 两者用的是**同一层加法壳**：相加会在第 ⑥ 段（换天那一帧背景切换正好也在抬盖）
     * 把亮度顶到 2.0，画面中央直接过曝成一整块白饼，玩家会以为掉进 bug。
     * 取 max 保证"任何一个来源要盖满就盖满"，且不会叠出设计值以外的亮度。
     *
     * ## 为什么只在这一处写
     *
     * 壳是**独占资源**：两个模块各写一次，最后写的那一次决定画面，
     * 于是"白闪被背景切换悄悄清掉"这类问题只能靠时序猜。集中在组合根合成。
     */
    private fun pushSkyCoverOpacity() {
        val combined = maxOf(skyBackdropCoverOpacity, approachFlashCover).coerceIn(0f, 1f)
        space?.setSkyCoverOpacity(combined)
    }

    /**
     * [DEBUG_APPROACH_DEMO] 的驱动：把窗外的调试恒星退到起点，再走一遍真实抵近动画。
     *
     * 只跑一次。它能证明的两件事：
     * ① **距离**从时间线起点收到到站（日志里的 `距=` 单调下降）；
     * ② **光球实体真的被挪了**（日志里的 `光球局部=` 在动）—— 这是"ECS 真的写入"的唯一现场证据，
     *   因为模拟器空间层进截图命中率低（KB C20：连拍 + 掩膜才筛得到，单张不能作证）。
     *
     * 需要 [DEBUG_START_IN_FRONT_OF_STAR] 才有星体层可动；没有就只打一行说明后停下。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun runApproachDemo(deltaSeconds: Float) {
        val portholeSpace = space ?: return
        if (approachDemoPhase == APPROACH_DEMO_DONE) return
        approachDemoElapsedSeconds += deltaSeconds.coerceAtLeast(0f)
        when (approachDemoPhase) {
            APPROACH_DEMO_WAIT -> {
                if (approachDemoElapsedSeconds < APPROACH_DEMO_DELAY_SECONDS) return
                if (!portholeSpace.hasStarLayer()) {
                    Log.w(TAG_EDITOR_HOST, "APPROACH-DEMO: 窗外没有星体层，演示停止")
                    approachDemoPhase = APPROACH_DEMO_DONE
                    return
                }
                portholeSpace.beginStarApproach()
                approachDemoPhase = APPROACH_DEMO_HOLD_FAR
                approachDemoHoldUntilSeconds = approachDemoElapsedSeconds + APPROACH_DEMO_FAR_HOLD_SECONDS
            }
            APPROACH_DEMO_HOLD_FAR -> {
                if (approachDemoElapsedSeconds < approachDemoHoldUntilSeconds) return
                portholeSpace.startStarArrivalApproach()
                approachDemoPhase = APPROACH_DEMO_WATCH
                approachDemoNextLogSeconds = approachDemoElapsedSeconds
            }
            else -> {
                if (approachDemoElapsedSeconds < approachDemoNextLogSeconds) return
                Log.i(TAG_EDITOR_HOST, "APPROACH-DEMO: ${portholeSpace.starApproachReadout()}")
                approachDemoNextLogSeconds += APPROACH_DEMO_LOG_INTERVAL_SECONDS
                if (portholeSpace.starApproachProgress() >= 1f) approachDemoPhase = APPROACH_DEMO_DONE
            }
        }
    }

    /**
     * [DEBUG_SKY_BACKDROP_DEMO] 的驱动：开局 [SKY_SWAP_DEMO_DELAY_SECONDS] 秒后发起一次切换。
     *
     * 只跑一次。演示动作是"把当前贴图再指一次"，所以**画面内容不会变** ——
     * 能看的只有日志（开始 → 已执行）与"事后窗内照常渲染"。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun runSkyBackdropDemo(deltaSeconds: Float) {
        if (skySwapDemoDone) return
        skySwapDemoElapsedSeconds += deltaSeconds
        if (skySwapDemoElapsedSeconds < SKY_SWAP_DEMO_DELAY_SECONDS) return
        skySwapDemoDone = true
        val accepted =
            requestSkySwap {
                Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: [演示] 背景切换动作已执行（贴图不变）")
            }
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: [演示] 请求背景切换 accepted=$accepted" +
                "（${SKY_SWAP_DEMO_DELAY_SECONDS}s 后发起）",
        )
    }

    /**
     * [DEBUG_VOID_SKY_DEMO] 的驱动：把最近的那个星系团当作"所在团"，强制切到虚空档。
     *
     * ## 为什么需要它
     *
     * 真实入口是"跃迁途中跳出跃迁"（空中退出），而那要求先锁定目标、充能 3 s、
     * 进入跃迁再拉回油门 —— 模拟器的空间面板拖不动滑杆（KB C13），这条链路没法自动跑。
     * 而虚空档的**验收对象是画面内容**（黑底 + 团成员星系 + 深空增亮），
     * 与"怎么到达那里"无关。所以用本开关直接把那一档的视觉状态摆出来。
     *
     * ## 它不做的事
     *
     * 不改 `WarpLocation`、不改飞行状态、不改面板文字 —— 层级链仍然显示真实所在。
     * 也就是说它**伪造的只是窗外**，不伪造"我在哪"。
     *
     * 日志前缀 `VOID-SKY`，含每个成员星系与团中心方向的角距（度）和半角（度）。
     */
    private fun runVoidSkyDemo() {
        if (appliedSkyProfile == SkyProfile.VOID) return
        val catalog = deepSky ?: return
        val cluster = warpTargeting?.targets?.firstOrNull {
            it.kind == WarpTargetKind.GALAXY_CLUSTER
        } ?: ProceduralUniverse.clusterTargets(catalog).firstOrNull() ?: return
        val galaxies =
            VoidSkyLayout.galaxiesOf(cluster, membersOfCluster(cluster))
        appliedSkyProfile = SkyProfile.VOID
        appliedProceduralGalaxyId = null
        val apply = { applySkyProfileNow(SkyProfile.VOID, galaxies) }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) apply()
        val layout =
            galaxies.joinToString(" ") { galaxy ->
                "「${galaxy.label}」@${"%.1f".format(angularDistanceDegrees(galaxy.direction, cluster.direction))}°" +
                    "/${"%.2f".format(galaxy.halfAngleDegrees)}°"
            }
        Log.i(
            TAG_EDITOR_HOST,
            "VOID-SKY: [演示] 强制虚空档 团=${cluster.name} 星系=${galaxies.size} " +
                "闪光切换=$accepted 天图=$layout",
        )
    }

    /**
     * [DEBUG_PROCEDURAL_SKY_DEMO] 的驱动：挑一个**不是银河系**的星系，强制切到程序化档。
     *
     * ## 为什么需要它
     *
     * 真实入口是"跃迁进另一个星系的行星系"，而模拟器没有可自动化的输入链路（KB C13）。
     * 程序化档要验收的是**画面内容**（有没有带 / 核球 / 尘埃、亮度锚点对不对），
     * 与"怎么到达"无关 —— 所以直接把那一档摆出来。
     *
     * ## 它不做什么
     *
     * 不改 `WarpLocation`、不改飞行状态、不改面板文字：伪造的只是窗外。
     * 天图仍在后台烘，就绪后由 [applyPendingProceduralSky] 在闪光里换上 ——
     * 这条路径与真实抵达**完全一致**，演示不绕过它。
     */
    private fun runProceduralSkyDemo() {
        if (appliedSkyProfile?.usesProceduralBackdrop == true) return
        val targeting = warpTargetingOrBuild() ?: return
        val galaxy =
            targeting.targets.firstOrNull {
                it.kind == WarpTargetKind.GALAXY && it.id != HomeGalaxy.ID
            } ?: return
        appliedSkyProfile = SkyProfile.PROCEDURAL
        appliedProceduralGalaxyId = galaxy.id
        GalaxySkyTextureCache.request(galaxy.id)
        val apply = { applySkyProfileNow(SkyProfile.PROCEDURAL, emptyList(), galaxy.id) }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) apply()
        Log.i(
            TAG_EDITOR_HOST,
            "GALAXY-SKY: [演示] 强制程序化档 星系=${galaxy.id}「${galaxy.name}」" +
                " 闪光切换=$accepted（天图后台烘焙中，就绪后会在闪光里换上）",
        )
    }

    /**
     * 拆舞台时释放本宿主持有的 GPU 资源。
     *
     * 只有 `PortholeSpace` 独占的那几份网格与程序化天图归这里管；
     * 银河带贴图所有权在调用方（同一张图给穹顶用）。**幂等**。
     */
    fun dispose() {
        // 舷窗布置收尾（P3-C1）：到这一步不再有编辑动作，把最后一份布置落盘。
        // 只在"有变更未写"时写，避免每次拆舞台都多一次同步 IO。
        runCatching {
            if (portholeSaveDirty) writePortholes(reason = "退出")
        }.onFailure { Log.w(TAG_EDITOR_HOST, "PORTHOLE-SAVE: 退出写盘失败 -> ${it.message}") }
        // 收尾写盘（P1-A7）：正常退出时把最后位置落盘。`lastSavedAddress` 为 null 说明
        // 这一轮还没写过（会话没跑起来），那就没什么可存的，不要凭空造一份"开局存档"。
        runCatching {
            val session = flight
            if (session != null && lastSavedAddress != null) {
                writeFlightSave(session, WarpAddress.of(session.location), reason = "退出")
            }
        }.onFailure { Log.w(TAG_EDITOR_HOST, "FLIGHT-SAVE: 退出写盘失败 -> ${it.message}") }
        // 先摘掉跨容器通道：Stage 拆了之后按钮的请求不能落到已死的 host 上
        TabletTerminalLink.unregister(tabletTerminalHandler)
        // 调试指令通道同样要关：Stage 关掉之后没人再 drain 队列，线程留着只会占端口
        debugCommandServer?.close()
        debugCommandServer = null
        // 切换机必须中止：否则下一次进场景时壳可能还停在"盖满"，窗内一片白。
        // 被丢掉的那次切换还要让调用方收拾资产（解码好的贴图没人会再用了）
        skyBackdrop.cancel()
        val dropped = pendingSkySwap
        pendingSkySwap = null
        runCatching { dropped?.onAbandoned?.invoke() }
        headPose?.stop()
        headPose = null
        // 壳体加载任务要一起收：Stage 拆了之后回调 `sync()` 会落到已死的 host 上
        tabletShellJob?.cancel()
        tabletShellJob = null
        tabletShellScope?.cancel()
        tabletShellScope = null
        // 加载好但没找到挂载机会（面板实体一直没登记）：这里释放掉，
        // 否则它会一直占着 1 张 1024² 贴图（池子在系统服务里，GC 管不到，KB C30）
        if (!tabletAttached) {
            tabletShell?.let { shell ->
                runCatching { shell.destroy() }
                    .onFailure { Log.w(TAG_EDITOR_HOST, "TABLET: 闲置壳体释放失败 -> ${it.message}") }
            }
        }
        tabletShell = null
        tabletShellFailed = false
        tabletBackplate = null
        tabletAttached = false
        tabletRefreshPending = false
        tabletTerminalRequested = false
        tabletParked = false
        tabletPoseRestoredOnce = false
        homePanelAutoCollapsed = false
        windowNavigator = null
        // 星图桌同样是本宿主持有的 GPU 资源：点云 / 雾壳 / 飞船标记的网格与 sprite 贴图、
        // 还有一张 3000×1500 的 CMB 贴图（≈18 MB，KB C54），全都是 `MeshResource` /
        // `TextureResource`，GC 管不到（KB C30）。`rigRoot` 又挂在 `content` 下，
        // 所以必须在 `space.dispose()` 之前「先摘实体、再关资源」（BUG-0091 / BUG-0092）。
        // 早先这里只放 space / 平板 / HUD，`starMapHost.dispose()` 全项目无人调用 ⇒ 每次
        // 进出 Stage（`remember(context)` 造新宿主）都漏一轮星图桌资源。
        // `starMapScope` 是长跑作用域（星表解析、CMB 解码），不 cancel 会让任务落在已死的 host 上。
        starMapScope.cancel()
        // 拆场景前把星图桌**当前**位置写回（需求 5a）。必须在 dispose 之前读：
        // dispose 之后 rig 已释放，拿不到"上次放在哪"。
        runCatching {
                val anchor = starMapHost.placedAnchorStageM()
                CabinLayoutStore.saveStarMap(appContext, Vec3(anchor.x, anchor.y, anchor.z))
            }
            .onFailure { Log.w(TAG_EDITOR_HOST, "CABIN-LAYOUT: 星图桌位置写回失败 -> ${it.message}") }
        runCatching { starMapHost.dispose() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "STARMAP: 星图桌释放失败 -> ${it.message}") }
        // 逼近模型同样是本宿主持有的 GPU 资源（图集贴图 + 一个 6 k 顶点的网格），
        // 必须在 `space.dispose()` **之前**先摘实体再关资源（BUG-0091 的教训），
        // 同时把烘焙线程关掉：它可能在 Stage 拆掉之后才烘完
        runCatching { warpApproachRig?.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "WARP-APPROACH: 释放失败 -> ${it.message}") }
        warpApproachRig = null
        // 离别模型同一套顺序（先摘实体、再关网格 / 材质，BUG-0091）
        runCatching { galaxyDepartureRig?.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "GALAXY-DEPARTURE: 释放失败 -> ${it.message}") }
        galaxyDepartureRig = null
        departureDemoGalaxyId = null
        lastSeenGalaxyId = null
        // 距离测试图同一条纪律：先摘实体、再关网格 / 材质（它挂在这个宿主的宇宙世界或 content 下）
        runCatching { galaxyDistanceChart?.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "GALAXY-CHART: 释放失败 -> ${it.message}") }
        galaxyDistanceChart = null
        // 深度图卡同理：它同样挂在这个宿主的宇宙世界或 content 下
        runCatching { depthPrecisionChart?.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "DEPTH-CHART: 释放失败 -> ${it.message}") }
        depthPrecisionChart = null
        depthPrecisionChartDistanceM = null
        depthPrecisionChartNearBehind = null
        depthPrecisionChartHostInRoom = null
        depthPrecisionChartSeparationM = null
        stopDebugApproach()
        // 全息地形盘：先摘实体、再关网格 / 材质（BUG-0091 的同一套顺序）
        runCatching { landingHologram?.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "LANDING-DISK: 释放失败 -> ${it.message}") }
        landingHologram = null
        // 舱内传送门：同上，先摘实体、再关网格 / 材质
        runCatching { egressPortalRig?.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "PORTAL: 释放失败 -> ${it.message}") }
        egressPortalRig = null
        egressPortalPlacedScanToken = -1
        egressPortalPlacedWhileDocked = false
        egressPortalNoFloorLoggedScanToken = -1
        landingReading = null
        landingBodyLabel = null
        surfaceApproach.cancel()
        // 航线执行器持有导航意图与接近状态：先停掉再清接近，避免 dispose 后还发意图
        routeDirector?.stop()
        routeDirector = null
        publishRouteRunInfo()
        landingTargetCenterAu = null
        landingTargetTerrain = null
        landingTargetSurfaceRadiusM = 0.0
        landingAssessNanos = 0L
        landingVerdictLogKey = null
        surfaceMode = SurfaceContactMode.FLIGHT
        terrainTakeoverLatch.reset()
        // T3 地形 rig：36 个槽位的网格 + 36 份片元材质 + 3 张地平线图贴图全是
        // `com.pico.spatial.runtime` 池子里的资源（GC 管不到，KB C30）。它必须在
        // `space.dispose()` 之前「先摘实体、再关资源」（BUG-0091 的顺序）。
        // 2026-11-19 之前这里**没有任何调用** —— `TerrainSurfaceRig.dispose()` 全项目 0 处调用，
        // 每进出一次 Stage 就漏一轮地形资源（与 BUG-0092 星图桌同一形态，见 BUG-0141）。
        runCatching { terrainSurfaceRig?.dispose() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "T3-RIG: 释放失败 -> ${it.message}") }
        terrainSurfaceRig = null
        terrainSurfaceRigBodyLabel = null
        terrainSurfaceRigSunDirection = null
        terrainSurfaceRigBuildScope?.cancel()
        terrainSurfaceRigBuildScope = null
        // 流式探针同样是本宿主持有的槽位池（`surface pin` 建的那一个），
        // 不 cancel 会让它继续往已摘除的容器里建实体
        terrainStreamProbe?.cancel()
        terrainStreamProbe = null
        terrainStreamProbeContent = null
        terrainStreamProbeScope?.cancel()
        terrainStreamProbeScope = null
        // 舷窗场景：先摘注册表监听、销毁实体树，再释放它引用的 `space`（缺口 #34）。
        // 顺序不能反：真实舷窗的宇宙世界挂在 space 里，先关 space 再销毁场景会拿到已释放的实体。
        scene?.let { previous ->
            runCatching { previous.destroy() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "PORTHOLE-SCENE: 场景销毁失败 -> ${it.message}") }
        }
        scene = null
        // 面板状态的注册表监听同样成对摘除（缺口 #34）：它握着旧面板的 Compose 状态
        state?.let { previous ->
            runCatching { previous.detach() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "PORTHOLE-STATE: 面板状态摘监听失败 -> ${it.message}") }
        }
        state = null
        space?.dispose()
        space = null
        // HUD 的贴图 / 材质是**本类**注册的 GPU 资源，不在 `space` 里：
        // 不在这里关就没人关（池子在系统服务里，GC 管不到，KB C30）。
        // 图标实体是按需补建的，同样要关。
        // 后台线程先停：它可能正握着一张待绑定的贴图，绑定已无意义（实体马上要被关）。
        // **停完不要重建**：旧实现这里紧跟一句 `hudTextureExecutor = newHudTextureExecutor()`，
        // 而本对象已经销毁、再也没有人会关它 ⇒ 每拆一次舷窗宿主就泄漏一个常驻线程（BUG-0073）。
        // "重新可用"的语义由新实例自己的字段初值负责（见字段声明）。
        hudTextureExecutor.shutdownNow()
        hudPanels.values.forEach { runCatching { it.close() } }
        hudPanels.clear()
        hudPanelPoses.clear()
        hudContents.clear()
        hudUploadedContents.clear()
        hudHub?.close()
        hudHub = null
        hudHubUploaded = false
        hudPrebakedWhileCollapsed = false
        hudHubPose = null
        hudIcon?.close()
        hudIcon = null
        // 门框竖线与光效是本类注册的材质（网格共享），必须在这里关
        hudEdgeLines.values.forEach { runCatching { it.close() } }
        hudEdgeLines.clear()
        hudPortalGlows.values.forEach { quads -> quads.forEach { runCatching { it.close() } } }
        hudPortalGlows.clear()
        // "露出窗口"网格不是共享网格，属于本类，必须显式释放（否则每拆一次舞台漏两张）
        hudCropMesh?.let { runCatching { it.close() } }
        hudCropMesh = null
        hudIconUploaded = false
        lastHudDrawNanos = 0L
        hudControllerRay.stop()
        hudDeckAzimuthDegrees = 0f
        hudDeckElevationOffsetDegrees = 0f
        hudCachedBodyIds = emptyList()
        hudCachedLockedId = null
        hudCachedPlanetRows = emptyList()
        resetHudGaze()
        // 导航球：实体与网格都是本类建的，舞台拆掉时要一起释放（网格不是共享资源）
        // 顺序：先关窗外侧镜像（它不拥有资源），再关 rig（资源的真正所有者）
        space?.setWorldDecorator(null)
        navSpherePortalLayer?.let { runCatching { it.close() } }
        navSpherePortalLayer = null
        navPortalMirrorEnabled = true
        navSphereRig?.let { runCatching { it.close() } }
        navSphereRig = null
        navAnchorDrag.reset()
        navAnchorGripOverride = false
        navAnchorGrabLogged = false
        // 位置清零：舞台重建后房间没变也重新按当前视角摆一次，
        // 否则换房间后标定物会停在新房间的墙外
        navAnchorPositionM = null
        // 舱内平行光：实体挂在内容容器根上，比 `space` 活得久，所以单独释放
        systemLight?.let { runCatching { it.release() } }
        systemLight = null
        systemLightIntensityOverride = null
        systemLightDirectionOverride = null
        systemLightReport = "未启用"
        // 程序化天图是**本类**注册的 GPU 资源，不在 `PortholeSpace` 里：
        // 不在这里关就没人关（池子在另一个进程，GC 管不到，KB C30）
        closeProceduralSkyTexture()
        // 地平线图烘焙作用域：烘焙可能在 Stage 拆掉之后才回来（512² 采样），
        // 不 cancel 会让它把结果写进已死的 host，并且占着 3 张已无人使用的贴图名额。
        terrainHorizonScope?.cancel()
        terrainHorizonScope = null
        terrainHorizonBakedSource = null
        terrainHorizonControls.forceElevationDeg(null)
    }

    /**
     * 尝试建成编辑器；输入不全时直接返回（幂等）。
     *
     * 建成后：状态可供面板读取、场景已订阅注册表、新窗会立刻出现在墙上。
     */
    fun sync() {
        val content = content ?: return
        // HUD 面板只挂一次：它不属于舷窗场景（场景每次换房间都会重建），
        // 而面板的贴图与材质要跨场景复用，所以挂在内容容器根上
        ensureHudEntities(content)
        // 导航球同理：它属于"第三层虚拟数据"，不随舷窗场景重建
        ensureNavSphereRig(content)
        // 舱内平行光（中央恒星）也只挂一次：它是"房间里的光源"，与舷窗场景无关
        ensureSystemLight(content)
        // 全息地形盘同理：悬在座舱里的读数面，不属于舷窗场景（阶段重建不该重来一次）
        ensureLandingHologram(content)
        // 舱内传送门圆盘同理：它是"房间地板上的一件东西"，与舷窗场景无关。
        // 只建一次；位置与外观由帧循环按 `PortalPlacement` / `PortalLooks` 写（唯一写者）。
        ensureEgressPortal(content)
        // 背板只挂一次：面板登记可能晚于 `initial`，所以每次同步都补一次。
        // 还要等壳体加载完成（`tabletShell` 就绪或已判定失败）：面板必须挂在可渲染实体下，
        // 壳体还在后台加载时挂载只会失败。加载完成 / 失败时都会再调一次 `sync()`。
        val shellReady = tabletShell != null || tabletShellFailed
        if (!tabletAttached && shellReady) {
            val panel = panelEntity
            if (panel != null) {
                val backplate = attachSettingsTablet(content, panel, tabletShell)
                tabletAttached = backplate != null
                tabletBackplate = backplate
                // 玩家在背板挂上之前就点过「打开平板终端」：这里补放一次；
                // 没点过也要摆一次 —— 平板"出现"的位置就是玩家当前视角前方，
                // 不能靠常量 `TABLET_POSITION_M` 定死（那是头姿到达之前的占位值）
                if (tabletAttached) {
                    if (tabletTerminalRequested) {
                        showTabletTerminal()
                    } else {
                        placeTabletInFrontOfViewer(sourceLabel = "头姿·首次出现")
                    }
                }
            }
        }
        val scan = scan ?: return
        val texture = texture ?: return
        if (appliedScanToken == scanToken) return

        // 选墙：**还没建过窗时**用「船头墙」（面积最大、朝向前方），
        // 因为默认要装的是整墙风挡，越宽飞行的空间感越强；
        // 玩家自己画过窗之后沿用 `bestWall`（最近的墙），
        // 否则每次启动都会把已有布置的宿主平面换到别的墙上，窗位看起来"跑了"。
        val wall =
            if (registry.snapshot().isEmpty()) {
                scan.noseWall() ?: scan.bestWall(
                    windowWidth = WINDOW_WIDTH_M,
                    windowHeight = WINDOW_HEIGHT_M,
                    sillHeight = WINDOW_SILL_HEIGHT_M,
                )
            } else {
                scan.bestWall(
                    windowWidth = WINDOW_WIDTH_M,
                    windowHeight = WINDOW_HEIGHT_M,
                    sillHeight = WINDOW_SILL_HEIGHT_M,
                )
            }
        if (wall == null) {
            // 有扫描数据但没有一面墙放得下窗：这是"无墙"态的一种，必须写进状态 ——
            // 否则平板会一直显示「正在扫描房间…」（缺口 #3）。
            if (!usingDemoRoom) {
                roomScanStatus =
                    if (scan.walls.isEmpty()) {
                        RoomScanStatus.of(scan)
                    } else {
                        RoomScanStatus.noHostableWall(scan, WINDOW_WIDTH_M, WINDOW_HEIGHT_M)
                    }
                Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 没有可承载的墙，编辑器暂不启用（${roomScanStatus.readout()}）")
            }
            return
        }
        scan.walls.forEach { Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: ${it.describe()}") }

        // 各方位承载面（墙 + 地板 + 天花板）：融合要求同平面，多面布置（上下左右）
        // 也只需要查这一张表。前墙就是 `bestWall` 选出的那面。
        val surfaces = buildRoomSurfaces(scan, wall, playerEyePositionM())
        // 留给调试指令与平板换墙用：`sync()` 是局部变量，其余入口需要同一张表
        roomSurfaces = surfaces
        // 把地板高度交给全息星图：圆柱桌要立在地板上，而 Stage 原点不一定就在地面。
        // 模拟器那张假房间的地面实测在 y≈0.39 m（2026-11-13），不通知的话桌子的下半截
        // 埋进地板里，看起来就像"桌面塌到地面舷窗上"。
        surfaces.first(SurfaceKind.FLOOR)?.let { floor ->
            starMapHost.setFloorHeightM(floor.frame.originM.y)
        }
        val frontSurface =
            surfaces.first(SurfaceKind.FRONT)
                ?: run {
                    Log.w(TAG_EDITOR_HOST, "EDITOR-HOST: 前墙没有进承载面表，编辑器暂不启用")
                    return
                }
        val hostPlane = frontSurface.hostPlane

        // 缺口 #1：先尝试从存档恢复。必须排在任何 `install*Viewport` 之前 ——
        // 那些函数只在"注册表为空"时装默认窗，顺序反了会把玩家的布置顶掉。
        restorePortholesIfNeeded(surfaces)

        // 玩家新建的窗默认落在前墙中央、窗台高度（0.95 m）——
        // 与多舷窗测试布置里那扇正五边形（眼高 1.6 m）错开，不会一建就重叠。
        val spawnCenter =
            Point2(
                x = 0f,
                y = wall.surfaceVAtHeight(
                    wall.clampedWindowCenterY(WINDOW_HEIGHT_M, WINDOW_SILL_HEIGHT_M),
                ),
            )

        // 调试：多舷窗测试布置。必须在**建场景之前**写注册表 ——
        // 悬浮对照窗的"空中坐标系"是按记录 id 交给场景的（见 `PortholeScene.detachedFrames`）。
        val demo =
            if (DEBUG_MULTI_PORTHOLE_LAYOUT) {
                installMultiPortholeLayout(registry, surfaces)
                    .also { Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 多舷窗布置 ${it.describe()}") }
            } else {
                null
            }

        // 玩家还没建过窗时，默认开一扇**整墙观察窗**。
        //
        // 这纯粹是"没有窗就看不到窗外"的取证便利（窗外全被墙皮挡住），
        // **与船头方向无关**：船头由飞船姿态决定（模型姿态 `Δ` / 天球姿态 `A`），
        // 窗开在哪面墙上都不改变星空与星尘的流向（负责人 2026-11-04 明确）。
        // 只在注册表为空时装，玩家自己画过窗就不会被覆盖。
        //
        // 形状用「标点几何」（打点 → 凸包，ADR-0006 D3）：在墙面范围内按网格撒点，
        // 丢掉没有墙皮的采样点再取凸包。满铺整面墙，缺角处随墙皮缺口斜切；
        // 旧的切角矩形只保留为兜底（墙面太小 / 采样点退化时）。
        if (registry.snapshot().isEmpty()) {
            val markedId = installMarkedWallViewport(registry, frontSurface, wall.patches)
            if (markedId != null) {
                Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 默认整墙标点几何观察窗已装上 id=$markedId（仅取证用）")
            } else {
                installFlightViewport(registry, frontSurface)?.let { id ->
                    Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 标点几何窗不可用，回退切角矩形 id=$id（仅取证用）")
                }
            }
            // 五向观察舷窗（天顶 / 地面 / 左 / 右 / 后）：尺寸适中，不占整面墙。
            // 前墙那扇整墙风挡**不在这里** —— 它是船头视野，由上面两步负责。
            // 五个方向各一扇是为了实测"星尘在每扇窗的局部坐标里是否都对"：
            // 只看前窗的截图发现不了侧窗 / 后窗 / 顶窗的方向错误（2026-11-05 负责人要求）。
            if (DEBUG_OBSERVATION_PORTHOLES) {
                installObservationPortholes(registry, surfaces)
                    .also { Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 五向观察舷窗 ${it.describe()}") }
            }
        }

        // 重建前的收尾（缺口 #34）：旧场景的注册表监听必须摘掉、实体必须销毁，
        // 旧 `space` 的四份共用网格与材质也必须关 —— 否则每重扫一次房间就多一个监听、
        // 多一份原生资源（KB C30：池子在系统服务里，GC 管不到）。
        // 顺序不能反：旧场景的宇宙世界挂在旧 `space` 里，先销毁场景再关 space。
        scene?.let { previous ->
            runCatching { previous.destroy() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "PORTHOLE-SCENE: 旧场景销毁失败 -> ${it.message}") }
        }
        scene = null
        space?.let { previous ->
            runCatching { previous.dispose() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "PORTHOLE-SCENE: 旧 space 释放失败 -> ${it.message}") }
        }
        space = null
        // 旧面板状态也订阅着同一份注册表（`PortholeEditorState.init`），重建前必须摘掉，
        // 否则每重扫一次就多一个监听 + 一份已拆面板的 Compose 状态（缺口 #34）。
        state?.let { previous ->
            runCatching { previous.detach() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "PORTHOLE-STATE: 旧面板状态摘监听失败 -> ${it.message}") }
        }
        state = null
        Log.i(
            TAG_EDITOR_HOST,
            "PORTHOLE-SCENE: 重建场景（旧场景 / 旧 space / 旧面板状态已释放）注册表监听=${registry.listenerCount}",
        )
        val newState =
            PortholeEditorState(
                registry = registry,
                session = session,
                spawnHost = hostPlane,
                spawnCenterM = spawnCenter,
                // 换墙按"前 → 后 → 左右 → 地板 → 天花板"轮换（`buildRoomSurfaces` 已按这个顺序排）
                walls = surfaces.surfaces.map { surface ->
                    PortholeWallOption(host = surface.hostPlane, label = surfaceKindLabel(surface.kind))
                },
            )
        // S0 探针 C/D（V3–V4）：把窗外天球的背景壳放大到 60 km，验证两件事 ——
        // ① Portal 相机的**远平面**是否 ≥ 60 km（平台没有 CameraComponent，只能这样实测）；
        // ② 放大后星点 / 晕圈 / 深空三层是否仍全部可见。
        // 这是"背景壳随阶段放大"（`design/landing-and-terrain.md` §8.1 甲）能否成立的前提。
        // 产品构建里 `DEBUG_SKY_RADIUS_M = 0f`，等价于 `PORTHOLE_SKY_RADIUS_M`。
        val skyRadiusM = if (DEBUG_SKY_RADIUS_M > 0f) DEBUG_SKY_RADIUS_M else PORTHOLE_SKY_RADIUS_M
        if (DEBUG_SKY_RADIUS_M > 0f) {
            Log.i(
                TAG_EDITOR_HOST,
                "EDITOR-HOST: [S0] 天球半径 $PORTHOLE_SKY_RADIUS_M -> $skyRadiusM m " +
                    "（判据：窗外仍有银河带 + 星点 ⇒ 远平面 ≥ $skyRadiusM m）",
            )
        }
        val space =
            PortholeSpace(
                content = content,
                texture = texture,
                catalog = catalog,
                deepSky = deepSky,
                skyRadiusM = skyRadiusM,
                // 深空形态图集：星系格来自离线烘焙资产（`assets/deepsky/deep_sky_atlas.png`），
                // 缺失时 `sharedDeepSkyAtlasTexture` 自己回退到解析图集 —— 组合根只决定"读哪份"。
                deepSkyAtlasProvider = { sharedDeepSkyAtlasTexture(appContext) },
                // 真实地球皮肤：只有类地天体会用到（`EarthSkinSuitability` 在 PortholeSpace 里判），
                // 关掉开关时连读都不读（8 MB 像素数组不分配）。
                earthSkinProvider = {
                    if (DEBUG_EARTH_REAL_SKIN) EarthSkinLoader.load(appContext) else null
                },
                // 地形生成途径与碰撞侧共用同一个判定（`terrainReliefFor`）：T1 代理的顶点起伏
                // 必须与 T3 网格同一座山，否则 60° 边界两侧地貌对不上
                    terrainReliefProvider = { label, body -> terrainReliefFor(label, body) },
                // 天球系 → 天体固定系 的换算要用"到站船头"（系内局部 +Z 在天球上的方向）。
                // 传 lambda：换系时会变，构造时钉死一份会让皮肤经度从第二颗行星起就错 180°。
                starStageDirectionProvider = { cruiseStarDirection ?: Vec3.FORWARD },
                // DEM 贴图（ADR-0024 §4 的 P2）：`assets/earth/height_2048.png` 转成材质参数。
                // 进程内只建一份（8 MB 贴图池），失败返回 null ⇒ 着色器落在 8 条灰带占位图上。
                demTextureProvider = { EarthDemTexture.texture(appContext) },
                // 真实反照率（P2-B4 / Gap 17b）：`assets/earth/albedo_4096.png` 下采样成 2048×1024。
                // 与上面那张高程图进**不同** image 节点（`AlbedoImage`），只有地球会绑。
                albedoTextureProvider = { EarthAlbedoTexture.texture(appContext) },
            )
        this.space = space
        // 天球半径留一份给地面天空穹顶（穹顶半径 = 天球半径 × `SKY_DOME_RADIUS_SHARE`，
        // 必须在同一档上，否则贴地时星点会从穹顶外"漏"进来）
        portholeSkyRadiusM = skyRadiusM
        // 导航球已经建好的话（场景重建时是常态），新场景的每扇窗都要重新挂上"窗外侧"镜像
        navSpherePortalLayer?.let { layer -> space.setWorldDecorator(navPortalDecorator(layer)) }
        // 切换进行中重建场景（换房间 / 改画质触发重扫）：新场景的闪光壳要从当前进度起步，
        // 否则那一帧会露出正在被替换的天空
        space.setSkyCoverOpacity(skyBackdrop.coverOpacity)

        // 飞行：这里有三件事，别混（ADR-0015 §2.2）：
        // - `Δ`（`modelAttitude`）：模型在房间里的姿态 = 船体 → 舱室。开局水平正放；
        // - `R`（`skyRotation`）：整片天球在房间里的朝向 = 天球 → 舱室。只有飞行会改它；
        // - `A`（`shipAttitude`）：船在天球里的姿态，**只读导出** `R⁻¹Δ`。
        //
        // 窗外星空**不依赖任何一面墙**：舷窗只是观察口，房间哪面墙上开窗、开几扇、
        // 甚至一扇都不开，都不改变"飞船姿态 → 窗外星空"这条映射（负责人 2026-11-04 明确）。
        // 之前用前墙平面算一个 `P` 当基准，等于把"主窗"偷偷塞回设计里。
        //
        // 开局：`Δ₀ = I`（水平正放、船头朝 Stage −Z = 大舷窗那面墙）；
        // `A₀ = 银心方向`（普通开局）—— "开局窗外正前方是银心"由**船头真的指向银心**表达，
        // 不再是 `skyMount` 那种不参与代数的内容偏移（ADR-0015 §2.6 已删）。
        // 调试 / 跃迁瞄准这类"目标必须落在窗外正中"的入口自己知道目标方向，
        // 直接用那个方向当 `A₀`，不套银心基准。
        // 飞行会话只认**创建时**那一张目标表：星表若刚就绪而表还是降级表，此刻必须换掉，
        // 否则星图锁定写进来的 `chart:group/...` 在会话里查不到（落点 / 名字全是 `-`）
        ensureChartTargeting()
        val aimingStart =
            DEBUG_START_IN_FRONT_OF_STAR ||
                DEBUG_START_IN_FRONT_OF_COMPACT ||
                DEBUG_START_NEAR_PLANET
        val aimAttitude = warpAimAttitude(warpTargeting)
        // 开局两份姿态（ADR-0015 §2.6 / §4.5）：
        // - `Δ₀ = I`：模型在房间里**水平正放、船头朝大舷窗**（负责人 2026-11-04 要求）；
        // - `A₀`：船在天球里的朝向。普通开局 = 银心方向（"窗外正前方是银心"这条观感
        //   现在由**船头真的指向银心**表达，不再靠一个不参与代数的 `skyMount` 内容偏移）；
        //   瞄准类调试入口自己知道目标，`A₀ = I` 或 `warpAimAttitude`，让目标落在窗外正中。
        // - `R₀ = Δ₀ · A₀⁻¹`：由 `withShipAttitude` 自动算出，与旧版逐位相同（画面不变）。
        val openingModelAttitude = initialModelAttitude()
        // 普通开局已经搬进太阳系（`installOpeningSolarSystem`），所以 `A₀` 要指向**太阳**：
        // 船在所有轨道圆外侧、黄道面上方，第一眼是八条绕着太阳的椭圆。
        // 太阳系之外的开局（调试摆位 / 将来的自定义出生点）仍走银心基准。
        val openingShipAttitude =
            when {
                aimingStart -> FlightQuat.IDENTITY
                else -> aimAttitude ?: FlightQuat.facing(SolarSystemOpening.viewDirectionToStar)
            }
        // 存档（P1-A7）：**必须在建会话之前**解析 —— 层级是 `initialLocation`，构造时就定死。
        // 解析失败返回 null，下面的一切行为与没有存档完全一致（默认开局）。
        val restoredFlight = resolveRestoredFlightScene()
        val openingLocation =
            restoredFlight?.save?.address?.let { WarpAddress.locationOf(it) }
                ?: WarpLocation(galaxyId = HomeGalaxy.ID, systemId = SolarSystem.ID)
        val flightSession =
            FlightSession(
                initialState =
                    FlightState(throttle = 1f)
                        .withModelAttitude(openingModelAttitude)
                        .withShipAttitude(openingShipAttitude),
                targeting = warpTargeting,
                // 开局在**银河系内**（见 `universe/HomeGalaxy.kt` 的类注释）：
                // 窗外的母星系天球贴图只在银河系内成立，层级若写成"团外深空"，
                // 就等于"窗外身处银河系、仪表说不在任何星系里"，第一次跃迁必然自相矛盾。
                //
                // 第三级写 `systemId = Sol`：开局就**已经到站**（在太阳系里、轨道外侧），
                // 不是"跃迁到太阳系门口"。缺了它 `advanceSystemCruise` 会整段跳过，
                // 行星轨道线与地球角径都不会更新。
                //
                // 有存档时换成存档那一份（P1-A7）：层级与下面恢复的窗外必须是同一份，
                // 否则会出现"仪表说在 A 星系、窗外是太阳系"的自相矛盾。
                initialLocation = openingLocation,
                // 抵达前的天体门：后台预加载 Ready/Failed 后放行（见 ArrivalBodyPreload）
                arrivalReadiness = { landing -> arrivalBodyPreload.isReadyForGate(landing) },
                // 停靠输入闸（A1b）：判据唯一来源 = `surfaceApproach`，不接受第二份 `docked`。
                // 闸放在输入装饰链上，于是杆位 / 姿态 / 档位速度通道都过同一道门。
                inputFilter = { input ->
                    DockedInputGate.apply(
                        input = input,
                        docked = surfaceApproach.isDocked,
                        heldForwardSpeedKmPerSecond =
                            flight?.state?.value?.velocity?.forwardKmPerSecond?.toFloat() ?: 0f,
                    )
                },
            )
        val rig = SkyFlightRig(space)
        rig.apply(flightSession.state.value)
        flight = flightSession
        // 装载就绪探针（2026-11-26）：飞行段要不要降速，由"目标世界层级装好没有"决定。
        // 只有最终下行段有真正的异步装载器（`ArrivalBodyPreload`）；团→星系、星系→行星系
        // 两级的天图烘焙目前仍在**进入星系之后**才排队，飞不过去的部分先按"无需等待"处理。
        flightSession.setLegLoadReadyProbe { stage, arrivalTier ->
            when (stage) {
                LegLoadStage.SYSTEM_TO_ARRIVAL -> {
                    val landing = flightSession.plannedLanding
                    if (landing == null) {
                        // 这一段没有预定落点：没有东西可等（星体级目标 / 调试摆位）
                        true
                    } else {
                        // 2026-11-26：抵达门问**数据层**（`ArrivalBodyPreload`），不问分级泵。
                        // 跃迁途中窗外仍是**出发**系统，目的地在泵的逐天体就位表里根本不存在
                        // ⇒ 拿 `isPrimaryArrivalReady()` 回答会永久 `false`（装载段卡死），
                        // 或者在出发系统的某颗已经画好的天体会被当成"目的地已就位"（提前开门）。
                        // 泵的就位事件服务的是**装配窗口**（抵达表演期间按天体热替换），
                        // 不是这一问。见 `renderTierPump` 字段的 KDoc。
                        arrivalBodyPreload.isReadyForGate(landing)
                    }
                }
                LegLoadStage.CLUSTER_TO_GALAXY, LegLoadStage.GALAXY_TO_SYSTEM -> true
            }
        }
        // 离别的"上一次所在星系"基线：开局在银河系内，第一次飞出它才算离别
        lastSeenGalaxyId = flightSession.location.galaxyId
        // 返航目标的"静态那一份"（母星系 / 太阳系）：飞出母星系后会被动态目标替换
        baseHomeTargets =
            warpTargeting?.targets?.filter { HomeReturnTargets.isReturnTarget(it.id) } ?: emptyList()
        // 返航目标的第一处登记时机（`FlightSession.setHomeReturnTargets` 的 KDoc 第 ① 条）：
        // 会话刚建好、还没等到第一次 3 s 定时写盘。少了这一步，读档回到团外星系时
        // "银河系 / 太阳系"两个动态目标只在**下一次写盘**才出现，玩家在开局这段时间
        // 既锁不到返航目标，也看不到"回家"这一行（2026-11-25 实测）。
        updateHomeReturnTargets(
            flightSession,
            restoredFlight?.save?.positionLy ?: UniversalPosition.ORIGIN,
        )
        skyRig = rig
        // 剖面必须在这里定一次：开局在银河系内 = 母星系档。
        // 不写这一步的话，第一次"进虚空"会以为自己在母星系档、却把黑底再闪一次
        applySkyProfileOf(flightSession, "开局")

        // 开局就**已经到站**：太阳系 · 轨道外侧（唯一的"无跃迁到站"入口）。
        // 放在剖面之后、调试摆位之前：调试入口若被打开，应该盖掉这个默认开局。
        installOpeningSolarSystem()
        // 有存档就把这一套换成存档那一份（层级已经在 `initialLocation` 里）：
        // 先装默认开局再覆盖，保证"恢复失败"时窗外不会是空的
        if (restoredFlight != null && !applyRestoredFlightScene(restoredFlight, flightSession)) {
            // 解析阶段已经验证过天体非空，走到这里说明摆位本身失败（环境异常）：
            // 层级也必须退回默认，否则仪表与窗外对不上。这是**唯一的**恢复出口。
            Log.e(TAG_EDITOR_HOST, "SAVE: 恢复摆位失败，层级退回默认开局（太阳系）")
            flightSession.forceLocationForDebug(
                WarpLocation(galaxyId = HomeGalaxy.ID, systemId = SolarSystem.ID),
            )
            lastSeenGalaxyId = flightSession.location.galaxyId
            applySkyProfileOf(flightSession, "存档恢复失败")
        }

        // 调试：开局直接挂一颗"正前方"的中心天体
        // （判据与用法见 `DEBUG_START_IN_FRONT_OF_STAR` / `DEBUG_START_IN_FRONT_OF_COMPACT`）。
        // 放在 `rig.apply` 之后：天体层的网格创建与天球朝向无关，但先摆正姿态
        // 才能保证"日志里那行角径"对应的就是玩家一睁眼看到的那个画面。
        if (DEBUG_START_IN_FRONT_OF_COMPACT) installDebugCompactAhead()
        if (DEBUG_START_IN_FRONT_OF_STAR) installDebugStarAhead()
        if (DEBUG_START_NEAR_PLANET) installDebugPlanetAhead()
        if (DEBUG_START_NEAR_STAR) installDebugStarNear()

        // 星尘：每扇窗一个场，几何烘在**该窗的局部坐标**里。
        // 同一时刻同一颗尘埃在各自局部坐标里的相对速度不同（见 `StarDustWindowFrame`），
        // 所以不能用一个场套所有窗 —— 那样侧窗 / 后窗的方向必然是错的。
        val dust = StarDustRig()
        starDustRig = dust

        telemetry =
            buildFlightTelemetry(
                state = flightSession.state.value,
                targetFinder = targetFinder,
                throttleLeverPosition = flightSession.throttleLever(),
                tier = flightSession.tier(),
                warp = flightSession.warp,
                location = flightSession.location,
                overdriveHoldFraction = flightSession.overdriveHoldFraction(),
                arrivedSystem = arrivedSystem,
                arrivalHeadline = arrivalHeadline,
                locationChain = buildLocationChain(flightSession.location),
                dockedStructure = dockedStructureTargetOf(flightSession),
                supercruiseBand = flightSession.supercruiseBand(),
            )
        lastTelemetryNanos = 0L

        val newScene =
            PortholeScene(
                content = content,
                defaultFrame = frontSurface.frame,
                framesByPlane = surfaces.framesByPlane,
                universe = StarPortholeUniverse(space),
                detachedFrames = demo?.detachedFrames.orEmpty(),
            ).also { it.attach(registry) }

    scene = newScene
    // 新场景的判定参数是默认值（注视分区关）：把已灌过的值作废，下一帧按设置重灌一次
    appliedGazeHalfAngleDeg = null
        // 旧面板状态已在上面的重建收尾里摘掉监听（`state = null`），这里只是换成新的。
        state = newState
    // 布置落盘监听（缺口 #1）：注册表是唯一写者，变更后 1 s 内落盘一次
    attachPortholePersistence()
    appliedScanToken = scanToken
    // 场景重建后宇宙世界是新的：已抵达系统的天体层要重新挂一次（网格还是那一份）
    if (arrivedBodies.isNotEmpty()) space.showSkyBodies(arrivedBodies)
    // 轨道线网格**跟着 space 走**（它是在这个宇宙世界里的一个实体），所以重建场景后
    // 必须按当前船位重烘一次；天体表也要重新灌给新会话（新 `FlightSession` 的
    // `systemBodies` 是空的），否则平板导航页在新场景里列不出本系星体、锁定按钮永远灰着。
    val rebuildCruise = systemCruise
    val rebuildSystem = cruiseSystem
    val rebuildStarDirection = cruiseStarDirection
    if (rebuildCruise != null && rebuildSystem != null && rebuildStarDirection != null) {
        // 用**已经重新挂上去的那一份**天体算锁定方向：`arrivedBodies` 与 `showSkyBodies`
        // 是同一条数据，锁定的方向因此与窗外的光点逐位相同（BUG-0057）。
        flight?.setSystemBodies(
            systemBodyTargetsOf(rebuildSystem, arrivedBodies, rebuildCruise.distanceToStarAu()),
        )
        orbitRingRefresh.reset()
        refreshOrbitRings(
            system = rebuildSystem,
            cruise = rebuildCruise,
            starStageDirection = rebuildStarDirection,
            lockedPlanetName = flight?.warpTarget()?.takeIf { it.kind.isPlanetLike }?.name,
            force = true,
        )
    }
    // 剖面同理：新窗口的默认天空是"照相档的贴图 + 星点"，在虚空里重建场景要把
    // 黑底 / 星点关闭 / 深空亮度 / 团成员星系全部重写一遍（不走闪光，窗本来就是新的）
    appliedSkyProfile?.let { profile ->
        if (profile != SkyProfile.HOME) {
            val location = flight?.location ?: WarpLocation()
            applySkyProfileNow(
                profile = profile,
                galaxies = voidGalaxiesOf(location),
                proceduralGalaxyId = if (profile.usesProceduralBackdrop) location.galaxyId else null,
            )
        }
    }
        val openingState = flight?.state?.value
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: 就绪 墙=${wall.describe()} 平面=${hostPlane.planeId.value} " +
                "落点=(${spawnCenter.x}, ${spawnCenter.y}) 承载面=${surfaces.surfaces.size} " +
                "模型Δ=${openingState?.modelAttitude?.describe() ?: "无"} " +
                "天球R=${openingState?.skyRotation?.describe() ?: "无"} " +
                "船头(宇宙)=${openingState?.headingDirection()?.describe() ?: "无"}",
        )

        if (DEBUG_PORTHOLE_EDIT_DEMO) runAutoDemo(newState)
        if (DEBUG_TABLET_UI_TOUR) runTabletTour()
        if (DEBUG_TABLET_START_IN_FLIGHT) {
            shell.openFlight()
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 调试直达驾驶台 route=${shell.route}")
        }
    }

    // ==================================================================
    // HUD：虚拟信息面板 + 舷窗边缘目标箭头（docs/design/navigation-hud.md §5）
    // ==================================================================

    /** 面板是否**整块隐藏**（`hud hide`）。截图取证用；玩家日常用的是"收起成图标"。 */
    private var hudPanelHidden = false

    /**
     * 导航球球面线条的**单独开关**（`nav lines on|off|auto`，见 BUG-0162）。
     *
     * `null` = 跟随 `hudPanelHidden`（历史上的语义：`hud hide` 当"干净场景"用）。
     * 录制 / 取证需要"收起 2D 面板但保留准星与逃逸圈"，所以不能只有一个总开关。
     */
    private var navLinesOverride: Boolean? = null

    /**
     * 面板是否**展开**。`false` = 四块面板都不画，只剩中央球与 3° 图标；
     * 注视图标 0.4 s 可重新展开。
     */
    private var hudPanelExpanded = true

    /**
     * 四块面板实体（槽位 → 句柄）。
     *
     * 缺键 = 场景未就绪，或该块的网格 / 材质建不出来（缺一块不影响其余三块与飞行）。
     */
    private val hudPanels = EnumMap<HudPanelSlot, HudPanelEntity>(HudPanelSlot::class.java)

    /** 四块面板当前（阻尼后）的姿态。缺键 = 还没算过（首帧直接跟到目标）。 */
    private val hudPanelPoses = EnumMap<HudPanelSlot, HudPanelPose>(HudPanelSlot::class.java)

    /** 四块面板当前的内容快照；与 [hudUploadedContents] 相同的那块不重画。 */
    private val hudContents = EnumMap<HudPanelSlot, HudPanelContent>(HudPanelSlot::class.java)

    /** 已经上传到 GPU 的内容（相同就跳过这次 `TextureResource.create`）。 */
    private val hudUploadedContents = EnumMap<HudPanelSlot, HudPanelContent>(HudPanelSlot::class.java)

    /** 中央那颗球（整组旋转的把手）的实体；`null` = 建不出来（此时只能用 `hud azimuth`）。 */
    private var hudHub: HudPanelEntity? = null

    /** 球的贴图是否已上传：内容恒定，只画一次。 */
    private var hudHubUploaded = false

    /**
     * 收起态是否已经预烘焙过四块面板的贴图。
     *
     * 冷启动是收起态，贴图改为后台创建后要 4–5 s 才能全部就绪；不预烘焙的话，
     * 玩家展开那一刻看到的是「面板晚几秒才出现」。烘焙一轮后停止提交，避免收起态
     * 长期占用后台线程与空间渲染池。
     */
    private var hudPrebakedWhileCollapsed = false

    /** 本帧球的姿态（`null` = 还没算过）。 */
    private var hudHubPose: HudPanelPose? = null

    /**
     * 本帧**真正画进实体**的四块面板（姿态 + 可见宽度 + 沿右轴偏移，单位米 / Stage 坐标）。
     *
     * 由 [applyHudPlacement] 每帧写，供 [advanceHudPointer] 做命中判定 —— 命中真值只有一份，
     * 就是"屏幕上画出来的那一块"。不这么存的话命中只能按**目标姿态**现算，而摆位有 0.2 s
     * 阻尼、展开动画又把宽度收窄，于是命中框会领先画面（见 BUG-0072）。
     */
    private var hudVisiblePanels: Map<HudPanelSlot, HudDeckVisiblePanel> = emptyMap()

    /** 收起态图标实体（贴在球的位置；与面板共用四边形网格）。 */
    private var hudIcon: HudPanelEntity? = null

    /** 图标贴图是否已上传过：内容恒定，只画一次。 */
    private var hudIconUploaded = false

    /**
     * 手柄射线的**指向光标**实体（用户 2026-11-04 反馈"看不到指向光点"后新增）。
     *
     * 按需创建：只有真的拿到手柄射线时才挂。贴在命中点上（图标 / 球 / 某块面板），
     * 没命中时停在固定深度，玩家始终看得见"我在指哪"。
     */
    private var hudCursor: HudPanelEntity? = null

    /** 光标贴图是否已上传过：内容恒定（点 + 环），只画一次。 */
    private var hudCursorUploaded = false

    /**
     * 本帧光标到眼睛的距离（米）与是否贴在目标上；`null` = 本帧没画光标。
     *
     * 存在的唯一目的是**可从 `hud status` 判"光标贴在哪"**：贴在图标上约 0.95 m 且 `命中`，
     * 没命中时是兜底深度 1.15 m 且 `落空`（见 [HudDeckSpec.CURSOR_MISS_DISTANCE_M]）。
     * 模拟器截图拿不到空间层（KB C20），没有这个数就只能靠人眼在真机上盯。
     */
    private var hudCursorDistanceM: Float? = null

    /** 本帧光标是否贴在命中点上（`false` = 停在兜底深度）。 */
    private var hudCursorOnTarget = false

    /**
     * 四块面板的**开合表现**（沿外侧竖线滑进 / 滑出）。
     *
     * 这是"收起 / 展开"这件事的时间轴：`hudPanelExpanded` 只是**目标状态**（命中判定按它走），
     * 玩家真正看到的是这里的进度。两者分开之后，收起动画的 0.22 s 里点击语义立刻变成"收起态"，
     * 不必等画面滑完。
     */
    private val hudPortal = HudDeckPortal()

    /**
     * "露出窗口"网格（左 / 右各一张，`UV` 窗口每帧更新）。
     *
     * `null` = 两张网格建不出来：此时开合退化成"瞬间显示 / 隐藏"（不做动画），
     * 面板仍用共享的单位四边形。这条降级路径只影响观感，不影响命中与飞行。
     */
    private var hudCropMesh: HudDeckCropMesh? = null

    /** 每块面板外侧那条竖线（收起态唯一的可见物；面板从它里面滑出来）。 */
    private val hudEdgeLines = EnumMap<HudPanelSlot, HudSolidQuadEntity>(HudPanelSlot::class.java)

    /** 竖线吐出面板时跟着平移的方形光效（每块面板一组，见 `hudPortalGlowSquares`）。 */
    private val hudPortalGlows = EnumMap<HudPanelSlot, List<HudSolidQuadEntity>>(HudPanelSlot::class.java)

    /** 上一次记日志的开合阶段（只在切换时打一条，见 [logHudPortalPhaseIfChanged]）。 */
    private var hudPortalLastPhase: HudPortalPhase = HudPortalPhase.SHOWN

    /** 上一帧是否在画方形光效（只在"没有 → 有"时打一条，见 [logHudGlowSquaresIfStarted]）。 */
    private var hudPortalGlowWasVisible = false

    /**
     * 整组旋转角（度，0 = 用户拍板的默认四槽位）。
     *
     * 玩家握持中央球拖动时写它（见 [HudDeckHubGrab]），`hud azimuth` 也能直接写。
     * 四块面板的方位 = 这个角 + 槽位偏角；**球本身不跟着转**（它固定在中下方，
     * 转了就会跑到身后、再也抓不到）。
     */
    private var hudDeckAzimuthDegrees = 0f

    /**
     * 整组仰角偏移（度，调试用；产品值恒为 0）。
     *
     * 模拟器的头姿是静止的（俯角约 7°，KB C34），不给偏移就永远只能命中某一排：
     * `hud elevation -14` 把上排拉到视线上，`+14` 拉下排。
     */
    private var hudDeckElevationOffsetDegrees = 0f

    /** 行星行的停留锁定判定：指着同一块面板上的同一个目标 0.6 s 才锁定。 */
    private val hudRowDwell = HudLockDwell()

    /** 收起态图标的停留判定：一直指着它满 0.4 s 才展开。 */
    private val hudIconDwell = HudHoldDwell()

    /** 中央球的"指着 0.3 s 抓住 / 指着面板 0.2 s 放开"状态机。 */
    private val hudHubGrab = HudDeckHubGrab()

    /**
     * "视线离开面板 3 s 自动收起"的计时器（按槽位记）。
     *
     * 四块**全部**超时才整组收起成图标：只看一块时另外三块不该消失（那会让人
     * 以为界面坏了），而四块都不看时它们就是纯遮挡。
     */
    private val hudAutoCollapse = HudDeckAutoCollapse()

    /** 本次展开后已经超时收起的槽位；四块都收齐 → 整组收起成图标。 */
    private val hudExpiredSlots = mutableSetOf<HudPanelSlot>()

    /** 本帧的指向命中（注视或手柄射线）；`null` = 看着窗外。 */
    private var hudGazeHit: HudDeckHit? = null

    /** 本帧指向落在面板上的归一化点（`null` = 没打中面板）。 */
    private var hudGazePoint: HudPanelPoint? = null

    /**
     * 本帧指针的方位角 / 仰角（度，Stage 约定）。
     *
     * 为什么要单独存：`hud status` 里 `头视=` 是**头**的方向，`指向=` 只说明"用手柄还是注视"。
     * 而整组方位是由**指针**方位驱动 1:1 的，于是"面板为什么跑到侧后方"这类问题
     * 只能靠把这两个角度并排看才能定位（BUG-0023）。
     */
    private var hudPointerAzimuthDegreesLast = 0f

    /** 本帧指针的仰角（度，正 = 上）；与 [hudPointerAzimuthDegreesLast] 同一来源。 */
    private var hudPointerElevationDegreesLast = 0f

    /** 右手柄射线来源（适配层；拿不到位姿时自动退回注视）。 */
    private val hudControllerRay = ControllerRaySource()

    /**
     * 导航球的实体句柄；`null` = 还没建（房间扫描完成前）或建失败（整层不显示）。
     *
     * 与 HUD 面板一样挂在内容容器根上：它不属于任何一扇窗。
     */
    private var navSphereRig: NavSphereRig? = null

    /**
     * 导航球在**每扇舷窗 Portal 世界**里的镜像层（"窗外侧"）；`null` = 还没有 rig。
     *
     * 与 [navSphereRig] 共用同一份网格与材质，所以只要两者都活着，圈的重建与换色
     * 自动同时生效。关闭顺序：先关本层再关 rig（本层不拥有 GPU 资源）。
     */
    private var navSpherePortalLayer: NavSpherePortalLayer? = null

    /**
     * 窗外侧镜像是否允许写入（`nav portal off` 会置 false）。
     *
     * 默认 `true`；只有调试需要 A/B 时才关。关掉后 [updateNavSphere] 不再写那一份，
     * 否则玩家永远看不到"没有窗外侧"时的对照画面。
     */
    private var navPortalMirrorEnabled = true

    /**
     * 贴地云穹顶是否允许显示（`sky cloud off` 置 false）。
     *
     * 默认 `true`。云穹顶是透明面片，肉眼截图分不清"没画"和"画了一层很淡的云"，
     * 判据是同一机位的 A/B 逐块差，所以需要一个不改代码就能关掉它的开关。
     */
    private var cloudDomeVisible = true

    /**
     * 云团粒子层是否可见（`sky puffs off` 关掉，A/B 取证用）。
     *
     * 与 [cloudDomeVisible] 分开：底云与粒子是两层，"整片云有没有"与"粒子软边有没有
     * 盖住底云方块"是两个判据（见 `DebugCommand.SetCloudPuffsVisible`）。
     */
    private var cloudPuffsVisible = true

    /**
     * 空气透视层是否可见（`sky air off` 关掉，A/B 取证用）。
     *
     * 与云的两层都分开：这一层的契约是"空白天区逐像素不变"，
     * 只有单独开关它才能量到这条恒等性质（连带云一起关，差值里混着云）。
     */
    private var airDomeVisible = true

    /**
     * 最近一帧的目标标记（`nav status` 用）。
     *
     * 为什么不在这里现算：状态行可能在飞行会话还没建好 / 不是帧循环线程时被调用，
     * 现算要么需要 `A`（船体 → 天球姿态）要么需要整批目标，都会把状态行变成第二条计算路径。
     * 存最近一帧的输出，读数与实际渲染**必然一致**（就是同一份数据）。
     */
    private var lastNavTargetMarkers: List<NavTargetMarker> = emptyList()

    /** 最近一帧的指向箭头（已分档 / 已剔除可见区内目标）；`nav status` 用。 */
    private var lastNavTargetBadges: List<NavTargetBadge> = emptyList()

    /**
     * 上一次写"导航球目标 / 准星坐标"追踪日志的时刻（`System.nanoTime`）。
     *
     * 1 Hz 节流：这条采样要算两次开方 + 两次反余弦，逐帧写既没必要也会把 logcat 刷满。
     * 0 = 本段还没写过。
     */
    private var navProbeLogNanos: Long = 0L

    /**
     * 飞船标定物在 Stage 里的位置（米）。`null` = 还没摆过。
     *
     * 位置是**标定**结果（玩家拖着模型放到哪），与姿态分开存（见 [navAnchorAttitude]）。
     */
    private var navAnchorPositionM: Vec3? = null

    /**
     * 飞船标定物（= 锚点模型）相对**房间（Stage）**的姿态，即 ADR-0015 的 `Δ`；
     * **只有玩家抓握调整时才会变**（[FlightState.modelAttitude] 的镜像）。
     *
     * ## 为什么不再读 `FlightState` 里的"飞船姿态"
     *
     * 2026-11-04 负责人明确：房间是飞船的舱室，**房间 ↔ 飞船 ↔ 标定物三者刚性绑定**。
     * 所以推杆转向时，飞船（和它的舱室）在 Stage 里**不转**，转的是窗外的宇宙
     * （天球按 `R` 转，见 `applySkyOrientation`）。上一版这里直接读飞船姿态，
     * 于是每转一次舵，房间里的模型就跟着拧一下 —— 房间成了"会自己转的舱室"，
     * 与"刚性绑定"相悖（BUG-0033）。
     *
     * 拆分之后这份值就是 `FlightState.modelAttitude`：**不是第二份真值**，是同一份。
     * 拖动成功时用 `session.setModelAttitude(...)` 写回会话，下一帧从这里读回来；
     * 飞行 / 跃迁对准（写 `R`）永远碰不到它。
     *
     * ## 抓握门控
     *
     * 飞行中不允许抓（见 [updateNavSphere] 的 `gripHeld`）：抓着模型时飞船必然在减速 / 加速，
     * 一边转向一边重标定会让姿态真值跳变。
     */
    private var navAnchorAttitude: FlightQuat = initialModelAttitude()

    /** 标定物的抓握状态机（6DoF 拖动；纯逻辑，见 [NavAnchorDrag]）。 */
    private val navAnchorDrag = NavAnchorDrag()

    /**
     * 调试用的"握持键按住"覆盖（`nav anchor grab` 置位、`nav anchor release` 清）。
     *
     * 模拟器不派发握持事件（KB C37），没有这条覆盖就永远验不到拖动链路。
     * 真机上它恒为 `false`。
     */
    private var navAnchorGripOverride = false

    /** 上一次记录的抓握状态（只在边沿打日志）。 */
    private var navAnchorGrabLogged = false

    /** 本帧参与判定的是否是手柄射线（`hud status` 判读用）。 */
    private var hudPointerFromController = false

    /**
     * 指向来源的选择（`hud pointer` 调试指令；产品恒为 [HudPointerSource.AUTO]）。
     *
     * 模拟器会给右手柄一个静态占位位姿 ⇒ AUTO 下注视链路验不到，
     * 所以留一个强制切换的口子（见 `DebugCommand.SetHudPointerSource`）。
     */
    private var hudPointerSource = HudPointerSource.AUTO

    /**
     * 调试注入的"手柄射线"方位角（度）；`null` = 用真实手柄射线。
     *
     * 见 `DebugCommand.SetHudRay`：模拟器的右手柄位姿是静态占位（KB C37），
     * 不收这个口子就**没法**在模拟器上验"指着图标 / 面板"这条链路。
     */
    private var hudDebugRayAzimuthDegrees: Float? = null

    /** 调试注入射线的仰角（度，正 = 上）；[hudDebugRayAzimuthDegrees] 为 `null` 时忽略。 */
    private var hudDebugRayElevationDegrees: Float = 0f

    /** 上一次重画面板的时刻（纳秒）；0 = 还没画过。 */
    private var lastHudDrawNanos = 0L

    /**
     * 行星行缓存的来源星体 **id 列表**（逐项相同 = 没换系统，不必重排）。
     *
     * 不能存列表引用：巡航 / 到站流程每帧都重新摊一份星体表
     * （方向与距离必须跟着船位刷新），引用每帧都不同。
     */
    private var hudCachedBodyIds: List<String> = emptyList()

    /** 行星行缓存的锁定目标 id。 */
    private var hudCachedLockedId: String? = null

    /**
     * 行星行缓存的语言（切换界面语言必须重算：行里带类型名与轨道读数）。
     *
     * 默认中文：首帧与"没存过偏好"一致，避免冷启先闪一帧英文再变中文。
     */
    private var hudCachedReadoutLanguage: ReadoutLanguage = ReadoutLanguage.CHINESE

    /** 缓存的行星行（0..3 条）。 */
    private var hudCachedPlanetRows: List<HudPlanetRow> = emptyList()

    /** 四块面板内容的光栅化器（字体只选一次，长期复用）。 */
    private val hudDeckRasterizer = HudDeckRasterizer()

    /** 收起态图标的光栅化器（与旧单面板共用一套：图标内容恒定，只画一次）。 */
    private val hudIconRasterizer = HudPanelRasterizer()

    /**
     * HUD 贴图的后台上传线程（单线程、daemon）。
     *
     * 为什么必须异步：一张 640×576 贴图的 `TextureResource.create` 在模拟器上要
     * 700–900 ms（KB C50），冷启动首帧「四块面板 + 导航球 + 图标 + 光标」七张同帧
     * 创建，单帧 4.9 s，直接越过 WindowManager 的 5 s 输入分发超时（BUG-0049 残余）。
     *
     * 单线程而不是线程池：贴图创建要占空间渲染池，并发创建没有收益，还会把一次
     * 5 s 的排队摊成一堆 5 s 的争用；串行天然按顺序一帧绑一张。
     */
    private val hudTextureExecutor: ExecutorService = newHudTextureExecutor()

    /**
     * 新建一个 HUD 贴图上传线程（`val` + 初值：`dispose()` 只关不重建，
     * 否则每次拆窗泄漏一个常驻线程，见 BUG-0073）。
     */
    private fun newHudTextureExecutor(): ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "hud-texture-upload").apply { isDaemon = true }
        }

    /**
     * 平板「导航」页要显示的本系星体表（可观察快照）。
     *
     * ## 为什么由组合根发布，而不是界面直接问飞行会话
     *
     * 界面要能在**抵达新系统**时自动刷新。`FlightSession.systemBodyList()` 是普通字段，
     * 读它不会触发重组；而这两个量（星体表 / 锁定目标）都是飞行会话的状态，
     * 由组合根在帧循环里统一发布成 Compose 状态，界面只订阅 ——
     * 依赖方向仍是单向的，界面也不需要知道"星体表什么时候会变"。
     */
    var navigationBodies: List<WarpTarget> by mutableStateOf(emptyList())
        private set

    /** 导航页高亮的锁定目标；`null` = 没有锁定。 */
    var navigationLockedTarget: WarpTarget? by mutableStateOf(null)
        private set

    /**
     * 导航页要报的**停靠结构**（团 / 星系）；`null` = 没有停靠。
     *
     * 抵达结构后锁定会被清空，只认 [navigationLockedTarget] 会让导航页写"未锁定目标"。
     * 与遥测里的 `dockedStructure` 同源（都来自 `FlightSession.dockedStructureId`）。
     */
    var navigationDockedTarget: WarpTarget? by mutableStateOf(null)
        private set

    /** 导航页右上角的所在行星系标签（中心天体类型）；`null` = 不在行星系内。 */
    var navigationSystemLabel: String? by mutableStateOf(null)
        private set

    /**
     * 平板导航页「星图」区的数字键盘输入（缺口 #20）。
     *
     * 为什么是主机上的状态而不是面板里的 `remember`：调试指令（`starmap search`）与
     * 面板按键要写**同一份**输入，否则 adb 验过的与玩家按键的不是一条路径。
     */
    var starMapQuery: String by mutableStateOf("")
        private set

    /** 书签本体（Compose 状态）；对外只经 [starMapBookmarks] 暴露。 */
    private var starMapBookmarksState: StarMapTargetList by
        mutableStateOf(StarMapTargetList.empty(StarMapTargetList.BOOKMARK_CAPACITY))

    /** 最近访问本体（Compose 状态）；对外只经 [starMapHistory] 暴露。 */
    private var starMapHistoryState: StarMapTargetList by
        mutableStateOf(StarMapTargetList.empty(StarMapTargetList.HISTORY_CAPACITY))

    /** 本轮是否已经尝试过从存档恢复书签 / 历史（只试一次，失败就回空列表）。 */
    private var starMapNavRestoreAttempted: Boolean = false

    /** 最近一次星图操作的反馈（平板没有 toast，按钮点下去要有地方读）。 */
    var starMapNotice: String? by mutableStateOf(null)
        private set

    /**
     * 书签（惰性恢复）。
     *
     * 与 [routeDraft] 同一个理由：读盘不能放在宿主构造里（组合期做同步 IO 会拖慢首帧），
     * 第一次有人读（导航页打开 / 调试指令）时才读一次。
     */
    var starMapBookmarks: StarMapTargetList
        get() {
            restoreStarMapNavIfNeeded()
            return starMapBookmarksState
        }
        private set(value) {
            starMapBookmarksState = value
        }

    /** 最近访问（惰性恢复，与 [starMapBookmarks] 同一次读盘）。 */
    var starMapHistory: StarMapTargetList
        get() {
            restoreStarMapNavIfNeeded()
            return starMapHistoryState
        }
        private set(value) {
            starMapHistoryState = value
        }

    /** 星图区快照的缓存键：任何一项变了都要重建行（但滚动 / 别的状态变化不必重建）。 */
    private data class StarMapNavSectionKey(
        val query: String,
        val bookmarks: StarMapTargetList,
        val history: StarMapTargetList,
        val lockedId: String?,
        val catalogReady: Boolean,
        val catalogUnavailable: Boolean,
        val virtualBodies: Boolean,
        val notice: String?,
        /** 界面语言：专名映射（`星系群 PGC` → `cluster PGC`）随它变，必须进键。 */
        val language: AppLanguage,
    )

    private var starMapNavSectionKey: StarMapNavSectionKey? = null

    private var starMapNavSectionCache: StarMapNavSectionState = StarMapNavSectionState()

    /**
     * 平板导航页「星图」区要画的全部内容（搜索结果 / 书签 / 历史 / 反馈）。
     *
     * ## 为什么按 key 缓存
     *
     * 解析书签 / 历史要逐条回星表取目标（每条都会展开该群的成员）。导航页滚动时
     * Compose 会重跑内容 lambda，若每次都重建这几十条，滚动会掉帧。
     * key 里**只放会影响内容的量**，于是滚动不重建、锁定 / 输入 / 星表就绪才重建。
     */
    val starMapNavSection: StarMapNavSectionState
        get() {
            val catalog = starMapHost.catalog
            val virtualBodies = universeDataSettings.virtualBodiesEnabled
            val key =
                StarMapNavSectionKey(
                    query = starMapQuery,
                    bookmarks = starMapBookmarks,
                    history = starMapHistory,
                    lockedId = navigationLockedTarget?.id,
                    catalogReady = starMapHost.catalogReady,
                    catalogUnavailable = starMapHost.catalogUnavailable,
                    virtualBodies = virtualBodies,
                    notice = starMapNotice,
                    language = languageSettings.language,
                )
            if (key != starMapNavSectionKey) {
                starMapNavSectionKey = key
                val texts = readoutTextsOf(key.language)
                starMapNavSectionCache =
                    StarMapNavSectionState(
                        query = key.query,
                        hits =
                            starMapSearchRows(
                                catalog = catalog,
                                query = key.query,
                                lockedId = key.lockedId,
                                virtualBodies = virtualBodies,
                                texts = texts,
                            ),
                        bookmarks =
                            starMapListRows(
                                catalog = catalog,
                                ids = key.bookmarks.ids,
                                lockedId = key.lockedId,
                                virtualBodies = virtualBodies,
                                texts = texts,
                            ),
                        history =
                            starMapListRows(
                                catalog = catalog,
                                ids = key.history.ids,
                                lockedId = key.lockedId,
                                virtualBodies = virtualBodies,
                                texts = texts,
                            ),
                        notice = key.notice,
                        catalogReady = key.catalogReady,
                        catalogUnavailable = key.catalogUnavailable,
                    )
            }
            return starMapNavSectionCache
        }

    /**
     * 惰性恢复书签 / 历史。
     *
     * 只试一次：存档无效就回空列表，不反复读盘（与 `routeDraft` 的恢复纪律一致）。
     */
    private fun restoreStarMapNavIfNeeded() {
        if (starMapNavRestoreAttempted) return
        starMapNavRestoreAttempted = true
        starMapBookmarksState =
            starMapNavStore.readBookmarks()
                ?: StarMapTargetList.empty(StarMapTargetList.BOOKMARK_CAPACITY)
        starMapHistoryState =
            starMapNavStore.readHistory()
                ?: StarMapTargetList.empty(StarMapTargetList.HISTORY_CAPACITY)
    }

    /**
     * 平板导航页读的航线**草稿**（缺口 #4）。
     *
     * ## 为什么 getter 里做一次恢复
     *
     * 草稿要靠 `SharedPreferences` 读盘，而读盘不能放在类构造里（宿主在组合期创建，
     * 构造里做同步 IO 会拖慢首帧）。惰性恢复保证"第一次有人读草稿"（导航页打开 /
     * 调试指令）时才读一次，之后只读内存。
     *
     * ## 唯一写者是组合根
     *
     * 界面的加入 / 移除 / 清空 / 开始 / 停止都走本类的方法，界面不持有草稿副本 ——
     * 否则"界面里的草稿"与"存档里的航线"会各改一份。写路径统一经过
     * [publishRouteDraft]，落盘与发布一起发生。
     */
    var routeDraft: RouteDraft
        get() {
            restoreRouteDraftIfNeeded()
            return routeDraftState
        }
        private set(value) {
            routeDraftState = value
        }

    /** 草稿的 Compose 状态本体；[routeDraft] 负责惰性恢复后再读它。 */
    private var routeDraftState: RouteDraft by mutableStateOf(RouteDraft.EMPTY)

    /** 本轮是否已经尝试过从存档恢复航线（只试一次：恢复失败就回空草稿，不再反复读盘）。 */
    private var routeDraftRestoreAttempted: Boolean = false

    /**
     * 平板导航页读的航线执行读数（每帧由 [publishRouteRunInfo] 刷新）。
     *
     * 只读快照，界面用它显示"运行中 / 已结束 / 跳过几次"，不直接读 [routeDirector]。
     */
    var routeRunInfo: RouteRunInfo by mutableStateOf(RouteRunInfo())
        private set

    /**
     * 航线区最近一次操作的反馈（加入 / 移除 / 开始被拒 / 已停止）。
     *
     * 平板没有 toast，按钮点下去必须有个能读到的地方 —— 写在这里、由导航页显示。
     * `null` = 本轮还没有操作反馈。
     */
    var routeNotice: String? by mutableStateOf(null)
        private set

    /**
     * 建面板实体（场景就绪后由 [sync] 调用；幂等）。
     *
     * 建完**立刻**摆到当前目标姿态：不摆的话第一帧会出现在 Stage 原点（玩家脚下），
     * 看起来像"地板上闪了一块字"，而它其实只是还没被写过变换。
     */
    private fun ensureHudEntities(content: SpatialViewContent) {
        if (hudPanels.isNotEmpty()) return
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        val viewer = currentViewerPose()
        // 两块"露出窗口"网格先建：面板实体要用它们建 ModelEntity（滑进竖线时靠 UV 裁剪）。
        // 建不出来就退回共享单位四边形，开合退化成瞬间显示 / 隐藏（不影响命中与飞行）
        hudCropMesh = HudDeckCropMesh.create()
        HudPanelSlot.entries.forEach { slot ->
            val panel =
                HudPanelEntity.create(
                    content = content,
                    name = hudSlotEntityName(slot),
                    widthM = widthM,
                    heightM = heightM,
                    mesh = hudCropMesh?.meshOf(slot.side),
                ) ?: return@forEach
            val pose = hudDeckSlotPose(viewer.eyeM, slot, hudDeckAzimuthDegrees, hudDeckElevationOffsetDegrees)
            hudPanelPoses[slot] = pose
            panel.applyPose(pose, widthM, heightM)
            panel.setVisible(false)
            hudPanels[slot] = panel
        }
        ensureHudPortalDecor(content)
        // 中央那颗球：朝向眼睛的四边形贴一张径向渐变图（2.2° 下与球体网格肉眼无差）
        val hubSide = HudDeckSpec.hubDiameterMeters()
        val hub = HudPanelEntity.create(content, HUD_HUB_ENTITY_NAME, hubSide, hubSide)
        hudHub = hub
        if (hub != null) {
            val pose = hudDeckHubPose(viewer.eyeM, hudDeckAzimuthDegrees)
            hudHubPose = pose
            hub.applyPose(pose, hubSide, hubSide)
            hub.setVisible(false)
            // 手柄追踪在这里起：起不来（模拟器）就一路返回 null，判定退回注视
            hudControllerRay.start()
        }
        Log.i(
            TAG_EDITOR_HOST,
            "HUD: 四面板就绪 已挂=${hudPanels.size}/4 球=${if (hub != null) "已挂" else "未挂"} " +
                "尺寸=${"%.1f".format(widthM * 100f)}x${"%.1f".format(heightM * 100f)}cm " +
                "张角=${HudDeckSpec.PANEL_WIDTH_DEGREES}x" +
                "${"%.1f".format(HudDeckSpec.PANEL_HEIGHT_DEGREES)}° " +
                "距离=${HudDeckSpec.DISTANCE_M}m 偏角=±${"%.0f".format(HudDeckSpec.AZIMUTH_DEGREES)}° " +
                "仰角=±${"%.0f".format(HudDeckSpec.ELEVATION_TOP_DEGREES)}°",
        )
        // 四个槽位一落地就算"刚看过"：不标的话自动收起计时表里只有被指着过的槽位，
        // "四块全超时"永远凑不齐，收起就再也不会发生
        // 新舞台一律从"完全展开"开始：上一场的开合进度不能带到这一场
        hudPortal.snapShown(System.nanoTime() * NANOS_TO_SECONDS)
        markDeckSeen()
    }

    /**
     * 建导航球实体（场景就绪后由 [sync] 调用；幂等）。
     *
     * 与 HUD 一样挂在内容容器根上：它属于"第三层虚拟数据"，不随舷窗场景重建。
     * 建失败时整层不显示，**不影响飞行**（与 HUD 面板同一降级策略）。
     *
     * @param content 场景内容容器
     */
    private fun ensureNavSphereRig(content: SpatialViewContent) {
        if (navSphereRig != null) return
        if (navAnchorPositionM == null) {
            navAnchorPositionM = defaultNavAnchorPosition(currentViewerPose())
        }
        // 锁定读数层先建：它要组合根才有的三样（共享四边形 / 后台执行器 / 字体）。
        // 建失败只是读数不显示，准星与其余球面线条照旧（`attach` 内部已经 runCatching）。
        val readoutMesh = unitHudQuadMesh()
        val readout =
            readoutMesh?.let { mesh ->
                NavTargetReadoutQuad.attach(
                    content = content,
                    executor = hudTextureExecutor,
                    quadMesh = mesh,
                    typeface = HudPanelRasterizer.chooseTypeface(),
                )
            }
        // 准星下方的跃迁提示：与锁定读数共用同一份四边形 / 执行器 / 字体
        val hint =
            readoutMesh?.let { mesh ->
                NavWarpHintQuad.attach(
                    content = content,
                    executor = hudTextureExecutor,
                    quadMesh = mesh,
                    typeface = HudPanelRasterizer.chooseTypeface(),
                )
            }
        val rig = NavSphereRig.attach(content, navSphereSettings.radiusM, readout, hint)
        // 整层建失败时 rig 不会接管这两层的资源：贴图 / 材质要在这里收掉，否则泄漏
        if (rig == null) {
            runCatching { readout?.close() }
            runCatching { hint?.close() }
        }
        navSphereRig = rig
        // 窗外侧镜像**默认不建立**（BUG-0047 方案 A，用户 2026-11-06 选定）。
        //
        // 原因（模拟器实测）：球半径 5 m 大于"眼到舷窗窗面"的 3.3–4.7 m，球面大部分在
        // 不透明 Portal 窗面之后。原先靠这层镜像补出窗孔内那一份，结果一个标记的可见性
        // 被拆成"窗孔内 = Portal 世界相机"与"窗孔外 = 主相机"两条管线，边界处不互补，
        // 转向时整块闪 / 消失。现在 `NavSphereRig` 的线材质改为**不测深度**，
        // 房间侧一份就能连续覆盖窗孔内外，这层镜像不再需要。
        //
        // 类 `NavSpherePortalLayer` 与 `nav portal on|off` 保留：真机（房间是视频透视、
        // 没有 Portal 窗面深度）复核时可能还要用它做 A/B。
        Log.i(
            TAG_EDITOR_HOST,
            "NAV: ${if (navSphereRig == null) "建立失败（整层不显示）" else "就绪"} · ${navStatusLine()}",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "NAV: 窗外侧镜像 已停用（线条不测深度，房间侧单一路径覆盖窗孔内外）",
        )
    }

    /**
     * 建舱内那盏**平行光**（幂等）。
     *
     * ## 它为什么属于宿主而不属于舷窗场景
     *
     * 这盏灯照的是**房间里的 PBR 材质**（窗框 / 离墙玻璃 / 平板背板），
     * 与"窗外画什么"无关；舷窗场景每次换房间都会重建，灯不该跟着重来一次
     * （重建要走一次实体创建 + 首次材质编译，KB：首帧停顿）。
     *
     * 建失败只让舱内失去"真实光照"（窗框退回 `emissive` 兜底），不影响飞行。
     *
     * @param content 场景内容容器
     */
    private fun ensureSystemLight(content: SpatialViewContent) {
        if (systemLight != null) return
        systemLight = SystemLightRig.attach(content)
        systemLightReport =
            if (systemLight == null) "建立失败（窗框退回自发光兜底）" else "已挂上（等首帧写入方向）"
    }

    /**
     * 把"窗外那颗主星"落成一盏平行光（每帧调用，内部按阈值跳过重复写入）。
     *
     * ## 数据同源
     *
     * 方向取**这一帧真正画在窗外的那颗星**（`bodies.first()`），不另算一遍 ——
     * BUG-0057 的教训：两套数据源描述同一件事，必然在某个船位上错位。
     * 亮度按中心天体光度 / 船距算，色温与窗外那颗星同一个黑体拟合。
     *
     * @param system 当前行星系
     * @param starStageDirection 船 → 主星的天球单位方向；`null` = 没有主星（深空 / 星系视图）
     * @param distanceAu 船到主星的距离（AU）
     */
    private fun updateSystemLight(
        system: PlanetarySystem,
        starStageDirection: Vec3?,
        distanceAu: Double,
    ) {
        val rig = systemLight
        if (rig == null) {
            systemLightReport = "未启用（建立失败）"
            return
        }
        val direction = systemLightDirectionOverride ?: starStageDirection
        if (direction == null) {
            rig.hide()
            systemLightReport = "关灯（没有主星方向）"
            return
        }
        // ---- 视半角：一处算清，三处共用（曝光自适应 / 主光 / 补光）----
        // 用**物理**半角（R/d），不是窗外那颗星"显示出来的"半角：显示半径被
        // LOD 与逼近常量改写过（`StarApproach` 的半径恒为到站值），拿它当光照依据
        // 会得到"贴到脸上时房间反而没变亮"的错值。
        val halfAngleDeg = SystemLightModel.apparentHalfAngleDeg(system.centerRadiusSolar, distanceAu)
        // 视觉光照自适应：越远"看起来越亮"、越近越低（人眼对高亮度对数压缩）。
        // 与星面 / 日冕同一个曲线 `StarExposure.surfaceGain`（负责人 2026-11-26 的要求）：
        // 窗外那颗星被压暗时，房间如果还是满亮，两者的关系就读反了。
        val eyeGain = StarExposure.surfaceGain(halfAngleDeg)
        val baseIntensity =
            systemLightIntensityOverride
                ?: SystemLightModel.intensityOf(system.centerLuminositySolar, distanceAu)
        val intensity = baseIntensity * eyeGain
        // 补光：整颗恒星占满舷窗时，窗口是一片大发光面，房间背光侧也该亮。
        val fillIntensity = intensity * SystemLightModel.fillShareOf(halfAngleDeg)
        val (red, green, blue) = SystemLightModel.colorOf(system.centerTemperatureK)
        rig.update(direction, red, green, blue, intensity, fillIntensity)
        systemLightReport =
            String.format(
                Locale.US,
                "方向=(%.2f, %.2f, %.2f) 强度=%.2f 色=(%.2f, %.2f, %.2f) 视半角=%.2f° " +
                    "曝光=%.2f 补光=%.2f 来源=%s%s",
                direction.x,
                direction.y,
                direction.z,
                intensity,
                red,
                green,
                blue,
                halfAngleDeg,
                eyeGain,
                fillIntensity,
                if (systemLightDirectionOverride == null) "恒星" else "指令",
                if (systemLightIntensityOverride == null) "" else "（强度指令）",
            )
    }

    /** `light status` 的一行读数（方向 / 强度 / 颜色 / 覆盖来源）。 */
    private fun systemLightStatusLine(): String =
        "LIGHT · 灯=${if (systemLight == null) "无" else "有"} $systemLightReport"

    /**
     * 全息地形盘只挂一次。
     *
     * 与 HUD / 导航球 / 舱内平行光同一层：它悬在座舱里，不属于"窗外画什么"，
     * 舷窗场景换房间重建时不该跟着重来一次（重建要走一次实体创建 + 材质首次编译）。
     * 建失败只是没有那块盘，降落判定与按钮照常工作（它们只依赖地形高度场）。
     *
     * @param content 场景内容容器
     */
    private fun ensureLandingHologram(content: SpatialViewContent) {
        if (landingHologram != null) return
        landingHologram = LandingHologram.attach(content)
    }

    /**
     * `hologram center|default`：把全息地形盘搬到视线正中 / 搬回产品位（**调试取证用**）。
     *
     * 产品位在视线下方约 29°，靠低头看全；模拟器的头姿固定为水平直视且没有相机位姿 API
     * （KB C11 / C22），所以拍摄产品位的盘面在模拟器上不可能。这条指令只改实体变换，
     * 不动判定、不动颜色、不改产品默认值 —— 取证完用 `hologram default` 复原。
     *
     * @param centered `true` = 搬到眼睛高度正前方；`false` = 回产品位
     * @return 一行给人看的结果（盘面还没建立时说清缺什么前置）
     */
    private fun centerLandingDiskLine(centered: Boolean): String {
        val hologram = landingHologram
            ?: return "LANDING-DISK: 全息盘还没建立（Stage 内容就绪后自动建，先等 1–2 s）"
        val target =
            if (centered) LandingHologram.CENTERED_POSITION_M else LandingHologram.HOLOGRAM_POSITION_M
        hologram.placeAt(target)
        Log.i(
            TAG_EDITOR_HOST,
            "LANDING-DISK: 盘面搬到${if (centered) "视线正中" else "产品位"} " +
                "(${formatFixed(target.x)}, ${formatFixed(target.y)}, ${formatFixed(target.z)})",
        )
        return "LANDING-DISK: 盘面位置=${if (centered) "视线正中" else "产品位"} " +
            "(${formatFixed(target.x)}, ${formatFixed(target.y)}, ${formatFixed(target.z)})"
    }

    /**
     * `hologram status`：一行全息盘读数。
     *
     * 盘面**不可见**有四种互不相同的原因：还没建立、离地太高（> 200 m）、下方没有解析地形、
     * 以及判定成立但颜色是红。这一行把前三种与"当前位置"分开写，省得下次再从截图猜。
     */
    private fun landingDiskStatusLine(): String {
        val hologram = landingHologram
        val position = hologram?.positionM
        val where =
            when {
                hologram == null -> "未建立"
                position != null && isSamePoint(position, LandingHologram.CENTERED_POSITION_M) ->
                    "调试取证位"
                else -> "产品位"
            }
        val posText =
            if (position == null) {
                "—"
            } else {
                "(${formatFixed(position.x)}, ${formatFixed(position.y)}, ${formatFixed(position.z)})"
            }
        val reading = landingReading
        val verdict = reading?.verdict?.name ?: "—"
        val altitude = reading?.altitudeM ?: Double.NaN
        return "LANDING-DISK · 建立=${hologram != null} 位置=$where $posText " +
            "判定=$verdict 离地=${formatFixed(altitude.toFloat())}m 下降中=$landingDescendingNow"
    }

    /**
     * `landing status`：一行降落模式读数（模式 / 地板 / 锁存 / 下降中 / 判定 / 离地 / 杆位）。
     *
     * 模拟器上"没进降落模式"与"进了但地板没生效"在画面上都表现为"船还在高处"，
     * 所以必须把模式与锁存读数分开打出来，判 5 m 悬停是否真的成立。
     */
    private fun landingModeStatusLine(): String {
        val reading = landingReading
        val verdict = reading?.verdict?.name ?: "—"
        val altitude = reading?.altitudeM ?: Double.NaN
        val lever = flight?.throttleLever()
        return "LANDING · 模式=${surfaceMode.name} " +
            "阶段=${surfaceApproach.phase.name} " +
            "地板=${formatFixed(surfaceMode.floorAltitudeM.toFloat())}m " +
            "锁存=$landedLatched 下降中=$landingDescendingNow " +
            "悬停=${if (surfaceApproach.phase == SurfacePhase.HOVER) "%.2fm".format(Locale.US, surfaceApproach.hoverAltitudeM) else "—"} " +
            "判定=$verdict 离地=${formatFixed(altitude.toFloat())}m " +
            "天体=${landingBodyLabel ?: "—"} " +
            "杆位=${lever?.let { formatFixed(it) } ?: "—"}"
    }

    /**
     * `landing start`：进自动降落 —— 与驾驶台「降落」按钮调**同一个** [requestLanding]。
     *
     * 存在的唯一理由是**取证入口**：模拟器点不到 3D 驾驶台按钮，而 5 m 悬停是唯一能
     * 穿过 T3 地形门槛（地球 87.2 m）的产品路径（BUG-0148 的触发前提）。
     * 前置判据全部由产品代码给（[LandingAttempt] 三态），这里只负责把"为什么没开始"
     * 翻译成一句人话，不另算一份判据。
     *
     * 2026-11-22 起**判定不是 READY 也能开始**（审查 #12）：`SCAN` 段负责横向找可落点，
     * 所以 `SLOPE` / `ROUGH` 时会先摆平再扫描，扫描 60 s 仍找不到才跳过。
     *
     * @return 一行给人看的结果（失败时说清缺哪一条前置）
     */
    private fun startLandingLine(): String {
        // 停靠态不早退：交给 [requestLanding] 回一个**具体**原因（审查 #14）。
        if (landingDescentActive && !surfaceApproach.isDocked) {
            return "LANDING: 已经在自动下降中（${landingModeStatusLine()}）"
        }
        val attempt = requestLanding()
        return when (attempt) {
            is LandingAttempt.Accepted ->
                "LANDING: 已开始接近 天体=${landingBodyLabel ?: "?"} " +
                    "阶段=${surfaceApproach.phase.name} " +
                    "判定=${landingReading?.verdict?.name ?: "?"} " +
                    "→ 悬停 ${formatFixed(SurfaceContactMode.LANDING.floorAltitudeM.toFloat())}m"
            is LandingAttempt.Retryable ->
                "LANDING: 暂时不能开始（${attempt.reason.label}；下一帧再试）"
            is LandingAttempt.Rejected ->
                "LANDING: 被拒绝（${attempt.reason.label}）"
        }
    }

    /**
     * `landing cancel`：取消自动下降，切回 [SurfaceContactMode.FLIGHT]（地板回到 100 m）。
     *
     * 已经锁存在 5 m 的情况不走这条：那要靠"背对天体 + 杆位 ≥ 0.60"起飞
     * （`LandingHold`），所以这里明确回一句，避免下一次误以为指令没生效。
     *
     * @return 一行给人看的结果
     */
    private fun cancelLandingLine(): String {
        if (surfaceApproach.isDocked) {
            return "LANDING: 已停靠（阶段=${surfaceApproach.phase.name}），中止接近在这里无效；" +
                "离开停靠用 `landing takeoff`（或背对天体把杆位推到≥${formatFixed(LandingHold.TAKEOFF_LEVER)}）"
        }
        if (!landingDescentActive) {
            return "LANDING: 没有正在进行的地表接近（模式=${surfaceMode.name} 阶段=${surfaceApproach.phase.name} " +
                "锁存=$landedLatched；" +
                "锁存中起飞要背对天体且杆位≥${formatFixed(LandingHold.TAKEOFF_LEVER)}）"
        }
        if (!cancelLanding("调试指令")) {
            return "LANDING: 中止被拒绝（模式=${surfaceMode.name} 阶段=${surfaceApproach.phase.name}），原因见日志"
        }
        return "LANDING: 接近流程已取消（模式=${surfaceMode.name} " +
            "地板=${formatFixed(surfaceMode.floorAltitudeM.toFloat())}m）"
    }

    /**
     * `landing takeoff`：从地表停靠起飞（与驾驶台「起飞」按钮同一条路径）。
     *
     * @return 一行给人看的结果（没停靠时说清当前阶段）
     */
    private fun takeoffLine(): String {
        if (!surfaceApproach.isDocked) {
            return "LANDING: 现在不是地表停靠（阶段=${surfaceApproach.phase.name} 锁存=$landedLatched）" +
                "，起飞只在停靠后可用"
        }
        requestTakeoff()
        return "LANDING: 已起飞 阶段=${surfaceApproach.phase.name} " +
            "→ ${formatFixed(SurfaceContactMode.FLIGHT.floorAltitudeM.toFloat())}m（约 20 s）"
    }

    /**
     * `route [status]`：一行航线执行读数。
     *
     * 视频录制时判"现在在摆位 / 下降 / 已停靠"靠这一行，不看画面猜；
     * 没有在跑航线时也明确回 `运行=false`，避免把"看错了"当成"指令没生效"。
     */
    private fun routeStatusLine(): String {
        val director = routeDirector ?: return "ROUTE · 运行=false"
        val runner = director.runner
        val target = runner.current
        val shownIndex =
            if (runner.isFinished) runner.waypointCount else runner.currentIndex + 1
        val lastSkip = runner.skippedWaypoints.lastOrNull()?.let {
            " 上次跳过=${it.bodyLabel}:${it.reason.label}"
        } ?: ""
        // 背面落点绕行（`DetourGates`）：只有真的绕过才印，否则每行都多一段无关读数
        val corridor =
            if (waypointApproachLabel != null && waypointCorridorLegsFlown > 0) {
                " 绕行=${waypointCorridorLegsFlown}段" +
                    (waypointCorridorGateDirection?.let { "（飞门中）" } ?: "")
            } else {
                ""
            }
        // `FINISHED` = 最后一个 LAND 停靠即结束（RouteRunner 的语义），此时必须报 `运行=false`；
        // 以前这里恒写 `true`，让"已经结束"看起来像"还在跑"（2026-11-25 火星降落实测踩到）。
        val running = !runner.isFinished
        return "ROUTE · 运行=$running 阶段=${runner.phase.name} " +
            "航点=$shownIndex/${runner.waypointCount} " +
            "天体=${target?.bodyLabel ?: "—"} 动作=${target?.action?.name ?: "—"} " +
            "跳过=${runner.skippedWaypoints.size}$corridor$lastSkip " +
            "接近阶段=${surfaceApproach.phase.name} 停靠=${surfaceApproach.isDocked}"
    }

    /**
     * `route draft`：一行航线草稿读数（草稿内容 + 执行状态 + 存档判据）。
     *
     * 为什么不用 `route status` 顶替：那个只回答"现在跑到哪"，回答不了
     * "我加的航点到底存进去了没有"。这里把草稿逐项打出来，配合重启后回读
     * 就是"持久化"这一条缺口的取证行。
     */
    private fun routeDraftStatusLine(): String {
        val draft = routeDraft
        val info = routeRunInfo
        val items = draft.waypoints.mapIndexed { index, waypoint ->
            "${index + 1}.${waypoint.bodyLabel}(${waypoint.action.name})"
        }
        val list = if (items.isEmpty()) "—" else items.joinToString(" ")
        val run = if (info.running) {
            "运行=true 阶段=${info.phaseLabel} 航点=${info.waypointNumber}/${info.waypointCount}"
        } else {
            "运行=false 上次结束=${info.finished}"
        }
        return "ROUTE-DRAFT · 航点=${draft.waypointCount} $run 跳过=${info.skippedCount} · $list"
    }

    /**
     * `route start`：启动航线（调试用最小执行器）。
     *
     * 这里的校验只有一类：**当前行星系的活星体表里有没有这个名字**。
     * 执行器**只发导航 / 起降意图**（[ShipOperations]），不摆位、不改船位；
     * 见 `docs/design/autopilot.md` §1.1 与 ADR-0027。
     *
     * `FLYBY` 与 `LAND` 都受理：飞越航点由导航消费者按
     * [RouteTarget.FLYBY_STANDOFF_MULTIPLE] 停在观测距离，执行器收到
     * `FLYBY_PASSED` 直接前进（不找落点）。
     *
     * 校验源必须是 `FlightSession.systemBodyList()`（与 `requestWaypointApproach` 同一份），
     * **不能**用写死的 `SolarSystem.SYSTEM`：跃迁到别的行星系之后，后者会让航线一条都起不来，
     * 还把"人已经在另一个系"误报成"Sol 里没有这颗"（BUG-0178，2026-11-23 模拟器实测）。
     *
     * @param plan 已解析的航线
     * @return 一行给人看的结果
     */
    private fun startRouteLine(plan: RoutePlan): String {
        val session =
            flight ?: return "ROUTE: 还没有飞行会话（Stage 内容就绪后再试）"
        if (surfaceApproach.isDocked) {
            return "ROUTE: 已经在地表停靠；先 `landing takeoff` 再启动航线"
        }
        val flybyCount = plan.waypoints.count { it.action == RouteAction.FLYBY }
        if (flybyCount > 0) {
            // 2026-11-30：`FLYBY` 已实现 —— 飞到天体 8 R 的观测距离、不交回地表接近、
            // 记 `FLYBY_PASSED` 后直接去下一点（`RouteTarget.FLYBY_STANDOFF_MULTIPLE`）。
            Log.i(
                TAG_EDITOR_HOST,
                "ROUTE: 航线含 $flybyCount 个 FLYBY 航点（飞越观测距=" +
                    "${RouteTarget.FLYBY_STANDOFF_MULTIPLE}R，不降落）",
            )
        }
        val systemLabel = session.location.systemId ?: "（不在任何行星系里）"
        val bodies = session.systemBodyList()
        // 名字与 id 都收进来：`requestWaypointApproach` 也是两者都认（`nav lock` 写的是 id）。
        val knownLabels = LinkedHashSet<String>(bodies.size * 2)
        bodies.forEach { body ->
            knownLabels += body.name
            knownLabels += body.id
        }
        val unknown = RouteWaypointCheck.firstUnknown(plan.waypoints, knownLabels)
        if (unknown != null) {
            val known = bodies.joinToString(" / ") { it.name }
            return "ROUTE: 行星系「$systemLabel」里没有「${unknown.bodyLabel}」；" +
                "可用：${known.ifEmpty { "无（本系没有可导航天体）" }}"
        }
        // 已有航线在跑：先停掉，避免两个执行器抢同一份接近状态（单一所有者）。
        routeDirector?.stop()
        if (landingDescentActive) cancelLanding("启动新航线")
        val director = RouteDirector(runner = RouteRunner(plan), ship = dockedShipOperations())
        val hasWaypoints = director.start()
        routeDirector = director
        if (!hasWaypoints) {
            Log.w(TAG_EDITOR_HOST, "ROUTE: 空航线，启动即结束")
            return "ROUTE: 空航线，没有航点可飞"
        }
        val runner = director.runner
        val first = runner.current
        Log.i(
            TAG_EDITOR_HOST,
            "ROUTE: 开始 行星系=$systemLabel 航点=${runner.waypointCount} " +
                "首个=${first?.bodyLabel}(${first?.latitudeDegrees}, ${first?.longitudeDegrees})",
        )
        return "ROUTE: 已开始 航点=${runner.waypointCount} " +
            "首个=${first?.bodyLabel}；只发导航意图（不摆位），用 `route status` 看进度"
    }

    /**
     * `route stop`：停止航线；正在下降则一并取消接近。
     *
     * 已停靠时**不自动起飞**：停靠态的解锁只有产品入口（起飞按钮 / `landing takeoff`），
     * 航线停止不该顺手改产品状态。
     */
    private fun stopRouteLine(): String {
        val director = routeDirector ?: return "ROUTE: 当前没有在跑航线"
        val runner = director.runner
        val progress = "阶段=${runner.phase.name} " +
            "航点=${runner.currentIndex}/${runner.waypointCount} 跳过=${runner.skippedWaypoints.size}"
        director.stop()
        routeDirector = null
        if (landingDescentActive) cancelLanding("航线停止")
        Log.i(TAG_EDITOR_HOST, "ROUTE: 已停止（$progress）")
        return "ROUTE: 已停止（$progress）"
    }

    // ---- 航线草稿（平板导航页 · 缺口 #4）----------------------------------------
    //
    // 界面与调试指令（`route add` / `route remove` / `route clear` / `route start`）
    // 走**同一组**方法：模拟器点不到 3D 面板按钮（KB C13），调试通道在这里是
    // "产品按钮的替身"，不是另一条实现路径。

    /**
     * 导航页「加入锁定目标」按钮：把当前锁定的本系天体加成一个降落航点。
     *
     * @return 一行给人看的结果（同时写进 [routeNotice] 供导航页显示）
     */
    fun addLockedRouteWaypoint(): String {
        val target = navigationLockedTarget
            ?: return publishRouteNotice("航线：先锁定一颗本系天体（上面的列表点一行），再点「加入锁定目标」")
        return appendRouteWaypoint(target)
    }

    /**
     * 「加入锁定目标」是否可点：锁定的必须是**当前星体表里**的一颗。
     *
     * 锁到星图目标（团 / 星系）时不可点：航点只能落在当前行星系内，
     * 让按钮变暗比按下后回一句"不行"更早把条件讲清。
     *
     * @return `true` = 可以加入
     */
    fun canAddLockedRouteWaypoint(): Boolean {
        val target = navigationLockedTarget ?: return false
        return navigationBodies.any { it.id == target.id }
    }

    /**
     * 按名字 / id 加入航点（导航页传显示名，`route add` 传玩家输入）。
     *
     * ## 为什么认显示名而不是内部 id
     *
     * 航线里存的 `bodyLabel` 就是玩家看到的名字，校验用的也是
     * `FlightSession.systemBodyList()` 的 `name`（BUG-0178 订正过：三处必须同源）。
     * 内部 id 也认，只是第二把钥匙 —— 只有玩家从星图 / HUD 抄下来的名字时才用得到。
     *
     * @param query 显示名或 id（精确匹配）
     * @return 一行给人看的结果
     */
    private fun addRouteWaypoint(query: String): String {
        val body =
            navigationBodies.firstOrNull { it.id == query }
                ?: navigationBodies.firstOrNull { it.name == query }
        if (body == null) {
            val known = navigationBodies.joinToString(" / ") { it.name }
            return publishRouteNotice(
                "航线：本系没有「$query」；可用：${known.ifEmpty { "无（不在行星系内）" }}",
            )
        }
        return appendRouteWaypoint(body)
    }

    /**
     * 把一颗本系天体追加成航点（导航页与 `route add` 的共同落点）。
     *
     * @param body 当前星体表里的一颗天体
     * @return 一行给人看的结果
     */
    private fun appendRouteWaypoint(body: WarpTarget): String {
        val draft = routeDraft
        if (routeRunInfo.running) {
            return publishRouteNotice("航线：正在运行，先「停止」再改航点（执行中的航线不允许被改）")
        }
        if (navigationBodies.none { it.id == body.id }) {
            return publishRouteNotice("航线：${body.name} 不是本系天体，航点只能落在当前行星系")
        }
        val waypoint = RouteTarget(bodyLabel = body.name, action = RouteAction.LAND)
        publishRouteDraft(draft.append(waypoint))
        Log.i(
            TAG_EDITOR_HOST,
            "ROUTE-DRAFT: 加入 ${body.name} 共 ${routeDraftState.waypointCount} 个航点",
        )
        return publishRouteNotice("航线：已加入 ${body.name}（共 ${routeDraftState.waypointCount} 个航点）")
    }

    /**
     * 导航页某一行「移除」：按草稿下标删掉一个航点。
     *
     * @param index 草稿下标（0 起，来自 [RouteDraftRow]；不要传显示序号）
     * @return 一行给人看的结果
     */
    fun removeRouteWaypoint(index: Int): String {
        val draft = routeDraft
        if (routeRunInfo.running) {
            return publishRouteNotice("航线：正在运行，先「停止」再改航点")
        }
        val removed = draft.waypointAt(index)
            ?: return publishRouteNotice("航线：没有第 ${index + 1} 个航点（当前 ${draft.waypointCount} 个）")
        publishRouteDraft(draft.without(index))
        Log.i(TAG_EDITOR_HOST, "ROUTE-DRAFT: 移除 ${removed.bodyLabel} 剩 ${routeDraftState.waypointCount} 个航点")
        return publishRouteNotice("航线：已移除 ${removed.bodyLabel}（剩 ${routeDraftState.waypointCount} 个航点）")
    }

    /**
     * 导航页「清空」：丢掉整条草稿并清掉存档。
     *
     * @return 一行给人看的结果
     */
    fun clearRouteDraft(): String {
        val draft = routeDraft
        if (routeRunInfo.running) {
            return publishRouteNotice("航线：正在运行，先「停止」再清空")
        }
        if (draft.isEmpty) return publishRouteNotice("航线：草稿本来就是空的")
        publishRouteDraft(draft.cleared())
        Log.i(TAG_EDITOR_HOST, "ROUTE-DRAFT: 草稿已清空")
        return publishRouteNotice("航线：草稿已清空（存档一并清除）")
    }

    /**
     * 导航页「开始航线」：把草稿交给 [startRouteLine]（校验、停机旧航线、建执行器都在那里）。
     *
     * @return 一行给人看的结果（校验失败的原因原样回给导航页）
     */
    fun startRouteFromDraft(): String {
        val draft = routeDraft
        if (draft.isEmpty) {
            return publishRouteNotice("航线：草稿是空的，先锁定目标再「加入锁定目标」")
        }
        val line = startRouteLine(draft.plan())
        publishRouteRunInfo()
        return publishRouteNotice(line)
    }

    /**
     * 导航页「停止」：停掉执行器；正在下降则一并取消接近（与 `route stop` 同一条路）。
     *
     * @return 一行给人看的结果
     */
    fun stopRouteFromDraft(): String {
        val line = stopRouteLine()
        publishRouteRunInfo()
        return publishRouteNotice(line)
    }

    /**
     * 惰性恢复航线草稿（第一次读 [routeDraft] 时执行）。
     *
     * 只读一次：存档无效就回空草稿，不反复读盘（与舷窗布置的恢复口径一致）。
     */
    private fun restoreRouteDraftIfNeeded() {
        if (routeDraftRestoreAttempted) return
        routeDraftRestoreAttempted = true
        val stored = routePlanStore.read() ?: return
        if (stored.isEmpty) return
        routeDraftState = stored
        Log.i(TAG_EDITOR_HOST, "ROUTE-SAVE: 恢复航线草稿 ${stored.waypointCount} 个航点")
    }

    /**
     * 草稿唯一写入口：发布状态 + 落盘 + 刷新执行读数。
     *
     * 空草稿连同存档一起清掉（而不是写一份只有注释头的文件）：
     * 下次启动读不到存档与读到空草稿是等效的，但前者日志更清楚。
     *
     * @param draft 新草稿
     */
    private fun publishRouteDraft(draft: RouteDraft) {
        routeDraftState = draft
        if (draft.isEmpty) {
            routePlanStore.clear()
        } else {
            routePlanStore.write(draft.plan())
        }
        publishRouteRunInfo()
    }

    /** 把执行器抽成只读快照发布；同值不触发重组（帧循环里每帧调用）。 */
    private fun publishRouteRunInfo() {
        val info = routeRunInfoOf(routeDirector)
        if (info != routeRunInfo) routeRunInfo = info
    }

    /**
     * 记一条航线操作反馈并原样返回（导航页显示 + 调试通道回执共用同一句话）。
     *
     * @param text 反馈文本
     * @return 原样返回的反馈文本
     */
    private fun publishRouteNotice(text: String): String {
        routeNotice = text
        return text
    }

    /**
     * 一帧的**航线推进**：把 [RouteDirector] 的判定落成意图，再把事件翻译成日志。
     *
     * ## 为什么它这么薄
     *
     * 阶段机与"发什么意图"都在 `autopilot` 里（`RouteDirector`），本类只做两件事：
     * 构造本帧遥测、把事件翻译成日志。这样接线写错会在 `RouteDirectorTest` 里变红，
     * 而不是只能在模拟器上看船不动。
     *
     * ## 顺序
     *
     * 在 [advanceSurfaceApproach] 之前调用：本帧先判"要不要开始 / 结束一段接近"，
     * 再由接近流程推进船位。这样"停靠当帧就起飞"不会多等一帧。
     *
     * ## 它不再摆位
     *
     * 2026-11-22（A1）起，航段之间**不再**调 [installDebugLand]：那是跳变
     * （`first-principles.mdc` §四）。位置只能由飞控推进；没有系内巡航控制器时
     * （A2 未做）航点会在等待超时后被跳过，日志里记 `航点不可达`——**这是正确结果**。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun advanceRoute(deltaSeconds: Float) {
        val director = routeDirector ?: return
        // 产品层主动放弃时**先**转交原因：它在 `advanceSurfaceApproach` 里取消了接近，
        // 到 director 看遥测时已经只能看到 IDLE，产品给的原因会丢（审查 #14）。
        pendingApproachAbortReason?.let { reason ->
            pendingApproachAbortReason = null
            director.noteProductAbort(reason)?.let { logRouteEvent(it) }
        }
        for (event in director.advance(deltaSeconds)) logRouteEvent(event)
        // 执行读数每帧刷新一次：阶段 / 跳过的变化只有这里知道；同值不会触发重组。
        publishRouteRunInfo()
    }

    /**
     * 航线日志里的"离地"片段。
     *
     * 遥测的 `altitudeM` 是**落点判定**的离地高度，判定挑的是全系最低的岩质天体，
     * 与当前航点不一定同一颗。航点是气巨（没有高度场）时它会印出几 AU 外某颗岩石天体的数字
     * （模拟器实测：抵达海王星时印 `离地=2802490802176m`，那是冥王星的读数）。
     * 这种数字比没有数字更坏 —— 会让人以为船在哪颗天体上空，所以不一致时只印"—"。
     *
     * @param event 航线事件（`altitudeM` 来自遥测）
     */
    private fun altitudeTextFor(event: RouteEvent): String =
        if (landingBodyLabel == event.bodyLabel) {
            "离地=${formatFixed(event.altitudeM.toFloat())}m"
        } else {
            "离地=—（落点判定天体=${landingBodyLabel ?: "?"} 不是本航点）"
        }

    /**
     * 把航线事件翻译成一行日志。
     *
     * 文案与级别只在这里决定：`autopilot` 不认识 `Log`，测试也不需要断言中文字符串。
     *
     * @param event 本帧发生的事件
     */
    private fun logRouteEvent(event: RouteEvent) {
        val prefix = "ROUTE: 航点 ${event.waypointNumber}/${event.waypointCount}"
        // 产品给的具体原因（例如"脚下没有解析地形"）单独拼一段，没有就不拼。
        val detail = event.detail?.let { " 产品原因=$it" } ?: ""
        // TRACE-PROBE(P09) 航线执行器事件：请求接近 / 到达 / 降落 / 停靠 / 跳过 / 完成。
        FlightTrace.event(TraceChannel.ROUTE, TraceCounters.ROUTE_EVENT) {
            "航线 航点 ${event.waypointNumber}/${event.waypointCount} ${event.kind.name}" +
                " 天体=${event.bodyLabel}" +
                (event.reason?.let { " 原因=${it.label}" } ?: "") +
                (if (event.altitudeM.isFinite()) " 离地=${formatFixed(event.altitudeM.toFloat())}m" else "") +
                detail
        }
        when (event.kind) {
            RouteEventKind.SEEKING ->
                Log.i(TAG_EDITOR_HOST, "$prefix 请求接近 天体=${event.bodyLabel}")
            RouteEventKind.NAVIGATION_REJECTED ->
                Log.w(TAG_EDITOR_HOST, "$prefix 导航意图被拒 天体=${event.bodyLabel}")
            RouteEventKind.ARRIVED ->
                Log.i(
                    TAG_EDITOR_HOST,
                    "$prefix 已到航点上空 天体=${event.bodyLabel} " +
                        "${altitudeTextFor(event)} → 等脚下判定",
                )
            RouteEventKind.FLYBY_PASSED ->
                Log.i(
                    TAG_EDITOR_HOST,
                    "$prefix 已到观测距离 天体=${event.bodyLabel} ${altitudeTextFor(event)} → 不降落，飞越",
                )
            RouteEventKind.LANDING_REQUESTED ->
                Log.i(
                    TAG_EDITOR_HOST,
                    "$prefix 开始自动降落 天体=${event.bodyLabel} ${altitudeTextFor(event)}",
                )
            RouteEventKind.LANDING_REJECTED ->
                Log.w(TAG_EDITOR_HOST, "$prefix 产品入口拒绝了降落，保持等待并重试$detail")
            RouteEventKind.TAKE_OFF_REQUESTED ->
                Log.i(
                    TAG_EDITOR_HOST,
                    "$prefix 已停靠 天体=${event.bodyLabel} → 自动起飞去下一点",
                )
            RouteEventKind.TAKE_OFF_REJECTED ->
                Log.w(TAG_EDITOR_HOST, "$prefix 起飞请求被拒 天体=${event.bodyLabel}")
            RouteEventKind.TAKE_OFF_FINISHED ->
                Log.i(TAG_EDITOR_HOST, "$prefix 起飞到位 → 下一个航点")
            RouteEventKind.SKIPPED ->
                Log.w(
                    TAG_EDITOR_HOST,
                    "$prefix 跳过 天体=${event.bodyLabel} " +
                        "原因=${event.reason?.label ?: "—"}$detail",
                )
            RouteEventKind.ROUTE_ABORTED ->
                Log.w(
                    TAG_EDITOR_HOST,
                    "$prefix 航线提前结束 天体=${event.bodyLabel} " +
                        "原因=${event.reason?.label ?: "—"}$detail",
                )
            RouteEventKind.FINISHED -> {
                val runner = routeDirector?.runner
                val abort = runner?.abortReason
                val tail =
                    if (abort != null) {
                        " 提前结束原因=${abort.label}"
                    } else {
                        ""
                    }
                Log.i(
                    TAG_EDITOR_HOST,
                    "ROUTE: 航线完成 天体=${event.bodyLabel} " +
                        "跳过=${runner?.skippedWaypoints?.size ?: 0}$tail",
                )
                // TRACE-PROBE(P09b) 航线完成时给一行本次会话的计数汇总。
                FlightTrace.line(TraceChannel.ROUTE) {
                    "航线完成 汇总 ${FlightTrace.summaryLine()}"
                }
            }
        }
    }

    /**
     * 组合根实现的那份 [ShipOperations]（**不含停靠闸**，闸套在 [dockedShipOperations] 外面）。
     *
     * 每个方法只表达"要什么"，落地一律交给既有产品入口：
     * - 姿态 / 推力 → [FlightControl] 的轴与杆（与平板、手柄同一条路）
     * - 档位 → [FlightSession.setTier]
     * - 导航 → **A1 只受理不推进**（真实巡航属 A2），见方法注释
     * - 降落 / 起飞 → [requestLanding] / [requestTakeoff] / [cancelLanding]
     *
     * @return 送给 [RouteDirector] 的消费者实现
     */
    private fun hostShipOperations(): ShipOperations =
        object : ShipOperations {
            override fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean {
                val control = flight ?: return false
                control.setAxis(FlightAxis.YAW, yaw)
                control.setAxis(FlightAxis.PITCH, pitch)
                control.setAxis(FlightAxis.ROLL, roll)
                return true
            }

            override fun requestThrustLever(position: Float): Boolean {
                val control = flight ?: return false
                control.setThrottleLever(position)
                return true
            }

            override fun requestTier(tier: ThrottleTier): Boolean {
                val session = flight ?: return false
                session.setTier(tier)
                return true
            }

            override fun requestWaypointApproach(waypoint: ShipWaypoint): Boolean {
                // A2（2026-11-22）：真实系内巡航。只做三件**意图**：锁定目标、转向、
                // 档位 / 杆位；船位仍由 `advanceSystemCruise` 按既有积分与限速推进。
                // **禁止**在这里塞 installDebugLand / 直接写船位把船挪过去。
                val session = flight ?: return false
                if (surfaceApproach.phase != SurfacePhase.IDLE) {
                    Log.i(
                        TAG_EDITOR_HOST,
                        "NAV: 拒绝 —— 地表接近流程进行中（阶段=${surfaceApproach.phase}）" +
                            " 天体=${waypoint.bodyLabel}",
                    )
                    return false
                }
                val body =
                    session.systemBodyList().firstOrNull {
                        it.name == waypoint.bodyLabel || it.id == waypoint.bodyLabel
                    }
                if (body == null) {
                    // 跨系航点要先把"天体 → 所在行星系"解出来（A7 连续坐标 / 星表反查），
                    // 现在如实拒绝：航线会当场跳过并记 `UNREACHABLE`，不是超时。
                    Log.i(
                        TAG_EDITOR_HOST,
                        "NAV: 拒绝 —— 天体不在当前行星系 天体=${waypoint.bodyLabel} " +
                            "本系可锁=${session.systemBodyList().size}（跨系属 A7，未实现）",
                    )
                    return false
                }
                val alreadyLocked = session.warpTarget()?.id == body.id
                if (!alreadyLocked && !session.lockTarget(body)) {
                    Log.i(
                        TAG_EDITOR_HOST,
                        "NAV: 拒绝 —— 锁定失败 天体=${body.name} 相位=${session.warp.phase.name}",
                    )
                    return false
                }
                waypointApproachLabel = body.name
                waypointArrivedLabel = null
                waypointDistanceAu = Double.NaN
                waypointSteerLogNanos = 0L
                waypointGeometryMissSinceNanos = 0L
                waypointStandoffMultiple =
                    if (waypoint.standoffMultiple.isFinite() && waypoint.standoffMultiple > 0.0) {
                        waypoint.standoffMultiple
                    } else {
                        0.0
                    }
                clearWaypointCorridor()
                // 落点经纬度（BUG-0191）：航线 `LAND` 的坐标在这里进入降落流程。
                // 只在天体固定系里记一个方向，下降时沿大圆弧横移到它正上方再降。
                waypointTargetLatitudeDeg = waypoint.latitudeDegrees
                waypointTargetLongitudeDeg = waypoint.longitudeDegrees
                waypointTargetDirectionLocal =
                    if (waypoint.latitudeDegrees.isFinite() && waypoint.longitudeDegrees.isFinite()) {
                        EarthSkin.directionOfLatitudeLongitudeDeg(
                            waypoint.latitudeDegrees,
                            waypoint.longitudeDegrees,
                        )
                    } else {
                        null
                    }
                waypointAlignLogNanos = 0L
                resetDescentProfileProbe("锁定新航点")
                Log.i(
                    TAG_EDITOR_HOST,
                    "NAV: 已锁定航点 天体=${body.name}（${body.kind.label}）" +
                        (if (alreadyLocked) " 沿用已有锁定" else " 新锁定") +
                        " 纬度=${waypoint.latitudeDegrees} 经度=${waypoint.longitudeDegrees}" +
                        (if (waypointTargetDirectionLocal == null) " 落点=未指定（按正下方降落）" else "") +
                        (
                            if (waypoint.standoffMultiple > 0.0) {
                                " 飞越观测距=%.1fR".format(Locale.US, waypoint.standoffMultiple)
                            } else {
                                ""
                            }
                            ),
                )
                FlightTrace.line(TraceChannel.NAV) {
                    "航点请求 天体=${body.name} 纬度=${waypoint.latitudeDegrees}" +
                        " 经度=${waypoint.longitudeDegrees} 落点已记录=${waypointTargetDirectionLocal != null}"
                }
                return true
            }

            override fun cancelWaypointApproach(): Boolean {
                if (waypointApproachLabel == null && waypointArrivedLabel == null) return true
                clearWaypointApproachAxes(flight)
                Log.i(
                    TAG_EDITOR_HOST,
                    "NAV: 已取消导航 天体=${waypointApproachLabel ?: waypointArrivedLabel ?: "?"}",
                )
                waypointApproachLabel = null
                waypointArrivedLabel = null
                waypointDistanceAu = Double.NaN
                waypointSteerLogNanos = 0L
                waypointGeometryMissSinceNanos = 0L
                waypointStandoffMultiple = 0.0
                waypointTargetLatitudeDeg = Double.NaN
                waypointTargetLongitudeDeg = Double.NaN
                waypointTargetDirectionLocal = null
                waypointAlignLogNanos = 0L
                resetDescentProfileProbe("取消导航")
                clearWaypointCorridor()
                return true
            }

            override fun requestLanding(): LandingAttempt =
                this@PortholeEditorHost.requestLanding()

            override fun requestTakeoff(): Boolean {
                this@PortholeEditorHost.requestTakeoff()
                return surfaceApproach.phase == SurfacePhase.TAKEOFF
            }

            override fun abortLanding(): Boolean = cancelLanding("航线中止接近")

            override fun readTelemetry(): ShipTelemetry {
                val reading = landingReading
                return ShipTelemetry(
                    surfacePhase = surfaceApproach.phase,
                    docked = surfaceApproach.isDocked,
                    altitudeM = reading?.altitudeM ?: Double.NaN,
                    siteBodyLabel = landingBodyLabel,
                    siteReady =
                        reading?.canLand == true &&
                            landingTargetCenterAu != null &&
                            landingTargetTerrain != null,
                    tier = flight?.tier() ?: ThrottleTier.SUBLIGHT,
                    arrivedBodyLabel = waypointArrivedLabel,
                    targetDistanceAu = waypointDistanceAu,
                    alignErrorM = lastSurfaceAlignErrorM,
                )
            }
        }

    /**
     * 给消费者套上**停靠闸**（[DockedInputGate] 的单一判据）。
     *
     * 停靠阶段以 [surfaceApproach] 为唯一权威，不接受第二份 `docked` 布尔：
     * 两份状态一定会漂移，而漂移的表现就是"日志说锁了、船还在动"（审查 #6）。
     */
    private fun dockedShipOperations(): ShipOperations =
        DockedShipOperations(
            delegate = hostShipOperations(),
            phaseSource = { surfaceApproach.phase },
        )

    /**
     * `shipops status`：打一行**契约层**读数（阶段 / 停靠 / 档位 / 各闸判定）。
     *
     * 判定直接问 [DockedInputGate]，与契约装饰器、`FlightSession` 输入闸同一个函数，
     * 所以这一行可以当作"闸门是否与日志一致"的判据。
     */
    private fun shipOpsStatusLine(): String {
        val docked = surfaceApproach.isDocked
        val telemetry = dockedShipOperations().readTelemetry()
        return "SHIPOPS：阶段=${telemetry.surfacePhase.name} 停靠=$docked " +
            "档位=${telemetry.tier.name} 模式=${surfaceMode.name} " +
            "允许改档=${DockedInputGate.allowsTierChange(docked)} " +
            "允许中止=${DockedInputGate.allowsLandingCancel(docked)} " +
            "允许起飞=${DockedInputGate.allowsTakeoffRequest(docked)}"
    }

    /**
     * `shipops tier <档位>`：经**契约**请求档位，并打出"受理 / 拒绝 + 档位前后值"。
     *
     * 停靠态判据：受理=false 且档位前后一致。只看前者不够——`requestTier` 接受了却没生效
     * 是另一种接错（例如委托写到了另一份状态）。
     */
    private fun shipOpsTierLine(tier: ThrottleTier): String {
        val before = flight?.tier()?.name ?: "?"
        val accepted = dockedShipOperations().requestTier(tier)
        val after = flight?.tier()?.name ?: "?"
        return "SHIPOPS：请求档位 ${tier.name} → ${if (accepted) "受理" else "拒绝"}；" +
            "档位 $before → $after"
    }

    /**
     * `shipops abort`：经**契约**中止地表接近，并打出模式 / 阶段的前后值。
     *
     * 停靠态判据：拒绝**且**两对值都不变（留下 `模式=FLIGHT` + `阶段=DOCKED` 就是缺陷）。
     */
    private fun shipOpsAbortLine(): String {
        val beforeMode = surfaceMode
        val beforePhase = surfaceApproach.phase
        val accepted = dockedShipOperations().abortLanding()
        return "SHIPOPS：请求中止接近 → ${if (accepted) "受理" else "拒绝"}；" +
            "模式 ${beforeMode.name} → ${surfaceMode.name} " +
            "阶段 ${beforePhase.name} → ${surfaceApproach.phase.name}"
    }

    /**
     * 两个 Stage 点是否重合（米，容差 1 mm）。
     *
     * 不用 `Vector3` 的 `==`：平台类型是否重写 `equals` 不在我们控制内，
     * 而这里要判的是"盘面在不在取证位"，写死坐标比较比赌相等语义可靠。
     */
    private fun isSamePoint(a: Vector3, b: Vector3): Boolean =
        kotlin.math.abs(a.x - b.x) < 0.001f &&
            kotlin.math.abs(a.y - b.y) < 0.001f &&
            kotlin.math.abs(a.z - b.z) < 0.001f

    /**
     * 每帧的**降落评估**：判船正下方那块足迹能不能落，并把结果同步给全息盘。
     *
     * ## 为什么按 [LANDING_ASSESS_INTERVAL_NANOS] 节流
     *
     * 一次评估要采 37 个点（每点一次 15 频带 fBm），判定与全息盘共用这一份采样。
     * 坡面与"下面是哪块地形"的变化尺度是米级（50 m/s 下 200 ms 走 10 m），
     * 每帧重算只会把主线程时间花在同一个答案上。判定变化时日志仍会立刻打出。
     *
     * ## 盘面何时显示
     *
     * 需求：**低于 200 m 开始显示**。太陡 / 太糙也要显示 —— 那正是"红盘"存在的意义
     * （玩家看到红盘才知道要换个地方）。只有"没有地形 / 还太高"才收起。
     *
     * @param bodyCenterAu 候选天体中心（AU，双精度）；`null` = 下方没有可降落的陆地
     * @param terrain 候选天体的解析高度场
     * @param surfaceRadiusM 候选天体的平均球面半径（米）
     * @param upUnit 船所在位置的单位径向（天体坐标）
     * @param altitudeM 船正下方离地高度（米，扫掠最小值）
     * @param label 候选天体名
     */
    @Suppress("LongParameterList")
    private fun updateLandingAssessment(
        bodyCenterAu: DoubleVec3?,
        terrain: TerrainHeightField?,
        surfaceRadiusM: Double,
        upUnit: DoubleVec3?,
        altitudeM: Double,
        label: String?,
        bodyClass: LandingBodyClass?,
    ) {
        val hologram = landingHologram
        if (bodyCenterAu == null || terrain == null || upUnit == null || label == null) {
            // 下方没有解析高度场（深空 / 只有气巨与恒星）：按钮禁用，盘面收起。
            // 下降中不该走到这里（目标天体在下降开始时就固定了），到了就说明目标丢了，直接放弃。
            if (landingDescentActive) cancelLanding("目标天体的地形不可用")
            landingReading = LandingSite.Reading(Double.NaN, Double.NaN, Double.NaN, LandingSite.Verdict.NO_TERRAIN)
            landingBodyLabel = null
            landingBodyClass = null
            landingAssessCenterAu = null
            landingVerdictLogKey = null
            runCatching { hologram?.hide() }
            return
        }
        val now = System.nanoTime()
        // 同一天体 + 还没到刷新时刻：沿用上一份读数（`landingReading` 不会为 null，
        // 因为它也是本方法写的；第一次进来 `landingAssessNanos = 0` 必然重算）
        if (landingAssessCenterAu == bodyCenterAu &&
            landingReading != null &&
            now - landingAssessNanos < LANDING_ASSESS_INTERVAL_NANOS
        ) {
            return
        }
        val patch =
            LandingSite.samplesOf(
                field = terrain,
                surfaceRadiusM = surfaceRadiusM,
                upUnit = upUnit,
                footprintRadiusM = LandingFootprint.radiusM,
            )
        // 判定与盘面用**同一份采样**：两处各采一次时，"盘上看着是绿坡"与"判定太陡"
        // 最坏会在 200 ms 后互相矛盾（各采一次的成本也是双份）
        val reading = LandingSite.assessPatch(patch, altitudeM)
        landingReading = reading
        landingBodyLabel = label
        landingBodyClass = bodyClass
        landingAssessCenterAu = bodyCenterAu
        landingAssessNanos = now
        // 下降目标：评估时就把"这颗天体的地形"记下来，按下降按钮时不必再等一帧
        landingTargetCenterAu = bodyCenterAu
        landingTargetTerrain = terrain
        landingTargetSurfaceRadiusM = surfaceRadiusM
        // 判定变化时打一行（读数每 200 ms 重算一次，逐帧打会刷屏）
        val logKey =
            "$label|${reading.verdict}|${reading.slopeDegrees.toInt()}|" +
                "${(reading.roughnessM * 10.0).toInt()}"
        if (logKey != landingVerdictLogKey) {
            landingVerdictLogKey = logKey
            Log.i(
                TAG_EDITOR_HOST,
                "LANDING: 判定=${reading.verdict} 天体=$label " +
                    "离地=${formatFixed(reading.altitudeM.toFloat())}m " +
                    "倾角=${formatFixed(reading.slopeDegrees.toFloat())}° " +
                    "起伏=${formatFixed(reading.roughnessM.toFloat())}m " +
                    "足迹半径=${formatFixed(LandingFootprint.radiusM.toFloat())}m",
            )
        }
        val showsDisk =
            reading.verdict != LandingSite.Verdict.NO_TERRAIN &&
                reading.verdict != LandingSite.Verdict.TOO_HIGH
        if (hologram == null || !showsDisk) {
            runCatching { hologram?.hide() }
            return
        }
        // 盘面与倾角判定用**同一份采样**（见上面 `patch`）：各采一次会让
        // "盘上看着是绿坡"与"判定太陡"在 200 ms 后互相矛盾，成本也是双份。
        val geometry = LandingDiskGeometry.build(patch)
        if (geometry == null) {
            runCatching { hologram.hide() }
            return
        }
        // 内容键只含"船下方方向"：盘面几何只由方向决定（高度只改颜色），
        // 所以垂直下降时一秒重建 60 次是没有意义的主线程开销。
        val diskKey =
            String.format(
                Locale.US,
                "%s|%.5f|%.5f|%.5f",
                label,
                upUnit.x,
                upUnit.y,
                upUnit.z,
            )
        hologram.show(geometry, ready = reading.canLand, key = diskKey)
    }

    /**
     * 驾驶台按下「降落」：切到 [SurfaceContactMode.LANDING]，开始**地表接近流程**。
     *
     * ## 前提（2026-11-22 起放宽，审查 #12）
     *
     * 只要求"有飞行会话 + 有降落评估 + 下降目标已记下"，**不要求足迹已经 `READY`**：
     * 接近流程的 `SCAN` 段就是用来横向漂移找可落点的，要求先 READY 才能进会让它永远不可达。
     * 判定为 `SLOPE` / `ROUGH` 时照样开始，由 `SCAN` 边走边重判，60 s 找不到就跳过该航点。
     *
     * 三态回答（[LandingAttempt]）让调用方区分"下一帧再试"与"这一趟落不下去"，
     * 不再用布尔逼迫航线靠超时猜原因（审查 #14）。
     *
     * ## 做了什么
     *
     * | 动作 | 为什么 |
     * | --- | --- |
     * | `surfaceMode = LANDING` | 5 m 地板 + 触地锁存（飞行模式的 100 m 地板会拒绝落下去）|
     * | `surfaceApproach.begin(离地高度)` | 交给状态机：先摆平（200 m）、再扫描、最后垂直下降 |
     * | `haltForwardSpeed` + `clampSpeedKmPerSecond` | 降落期间推力杆不该把船推着跑；侧移一起夹掉 |
     *
     * @return 受理 / 可重试 / 拒绝；拒绝时 [LandingAttempt.Rejected.reason] 是**具体**原因
     */
    fun requestLanding(): LandingAttempt {
        val attempt = requestLandingInternal()
        // 全流程证据：三态结果原样进 FLOW（受理 / 下一帧再试 / 这一趟落不下去）
        when (attempt) {
            LandingAttempt.Accepted ->
                flowStage(
                    FlowStage.SURFACE_APPROACH,
                    "ACCEPT",
                    "天体=${landingBodyLabel ?: "?"} 阶段=${surfaceApproach.phase.name}" +
                        " 离地=${landingReading?.altitudeM?.let { formatFixed(it.toFloat()) + "m" } ?: "无读数"}",
                )
            is LandingAttempt.Retryable ->
                flowStage(
                    FlowStage.SURFACE_APPROACH,
                    "RETRY",
                    "原因=${attempt.reason.label}（下一帧再试）",
                )
            is LandingAttempt.Rejected ->
                flowStage(
                    FlowStage.SURFACE_APPROACH,
                    "REJECT",
                    "原因=${attempt.reason.label}",
                )
        }
        return attempt
    }

    /**
     * [requestLanding] 的本体（三态判定与状态机接线）。
     *
     * 分成两层只为让"请求结果"只有一个出口：三态里的每个 `return` 都写一行 FLOW
     * 一定会漏一个分支，而漏掉的那个分支恰好就是"按钮点了没反应"的现场。
     */
    private fun requestLandingInternal(): LandingAttempt {
        // TRACE-PROBE(P14) 降落请求（含被拒）：记录"哪颗天体 / 哪个导航目标 / 当前读数"。
        FlightTrace.event(TraceChannel.LAND, TraceCounters.LAND_REQUEST) {
            "降落请求 天体=${landingBodyLabel ?: "?"}" +
                " 导航目标=${waypointArrivedLabel ?: waypointApproachLabel ?: "无"}" +
                " 离地=${landingReading?.altitudeM?.let { formatFixed(it.toFloat()) + "m" } ?: "无读数"}" +
                " 判定=${landingReading?.verdict ?: "无"}" +
                " 已停靠=${surfaceApproach.isDocked} 下降中=$landingDescentActive"
        }
        // 停靠态必须先判：`landingDescentActive` 在 DOCKED 也是 true（阶段 ≠ IDLE），
        // 放在后面会把"已停靠"误报成"已经在接近中"，调用方永远看不到真实原因。
        if (surfaceApproach.isDocked) {
            return LandingAttempt.Rejected(LandingRejectReason.ALREADY_DOCKED)
        }
        // ---- 登陆许可（2026-11-30）----
        // 这一类天体在主分支尚未开放（研发在 `labs/celestial-lab` 分支继续）。
        // 位置在"已停靠"之后、"已经在接近中"之前：前者状态下真正的原因必须是"已停靠"；
        // 而许可一旦不允许，本就不该存在进行中的接近。
        val bodyClass = landingBodyClass
        if (bodyClass != null && !LandingPermission.allows(bodyClass)) {
            Log.w(
                TAG_EDITOR_HOST,
                "LANDING: 拒绝接近 原因=${LandingRejectReason.BODY_NOT_PERMITTED.label} " +
                    "天体=${landingBodyLabel ?: "?"} 类别=${bodyClass.label} " +
                    "（${LandingPermission.describe()}）",
            )
            return LandingAttempt.Rejected(LandingRejectReason.BODY_NOT_PERMITTED)
        }
        if (landingDescentActive) return LandingAttempt.Accepted
        val session = flight ?: return LandingAttempt.Rejected(LandingRejectReason.NO_FLIGHT_SESSION)
        val reading =
            landingReading
                ?: return LandingAttempt.Retryable(LandingRejectReason.NO_LANDING_READING)
        if (landingTargetCenterAu == null || landingTargetTerrain == null) {
            return LandingAttempt.Retryable(LandingRejectReason.NO_TERRAIN)
        }
        // 航线导航期间（A2 系内巡航）必须落在**导航目标**那颗天体上。
        // 评估是按"全系最低离地的岩质天体"挑的，气巨航点旁边会挑到几 AU 外的岩石天体；
        // 不挡的话 `advanceSurfaceApproach` 会把船从气巨一路拖过去（BUG-0172）。
        LandingTargetGuard.rejectionFor(
                navigationTargetLabel = waypointArrivedLabel ?: waypointApproachLabel,
                landingCandidateLabel = landingBodyLabel,
            )
            ?.let { reason ->
                Log.w(
                    TAG_EDITOR_HOST,
                    "LANDING: 拒绝接近 原因=${reason.label} 导航目标=${waypointArrivedLabel ?: waypointApproachLabel} " +
                        "候选天体=${landingBodyLabel ?: "?"} —— 候选不是导航目标，不接受",
                )
                return LandingAttempt.Rejected(reason)
            }
        enterSurfaceMode(SurfaceContactMode.LANDING, "降落请求受理")
        val phase = surfaceApproach.begin(reading.altitudeM)
        session.haltForwardSpeed()
        // 1 mm/s：把侧移与残余速度一起夹掉（`<= 0` 会被忽略，所以不能传 0）
        session.clampSpeedKmPerSecond(0.001)
        Log.i(
            TAG_EDITOR_HOST,
            "LANDING: 开始接近地表 阶段=$phase 天体=${landingBodyLabel ?: "?"} " +
                "判定=${reading.verdict} " +
                "离地=${formatFixed(reading.altitudeM.toFloat())}m " +
                "倾角=${formatFixed(reading.slopeDegrees.toFloat())}° " +
                "起伏=${formatFixed(reading.roughnessM.toFloat())}m " +
                "→ 悬停 ${formatFixed(SurfaceContactMode.LANDING.floorAltitudeM.toFloat())}m",
        )
        FlightTrace.line(TraceChannel.LAND) {
            "降落受理 天体=${landingBodyLabel ?: "?"} 阶段=$phase 判定=${reading.verdict}" +
                " 离地=${formatFixed(reading.altitudeM.toFloat())}m"
        }
        return LandingAttempt.Accepted
    }

    /**
     * 驾驶台按下「起飞」：**解锁地表停靠**并自动升到 100 m，之后交回自动控制。
     *
     * ## 为什么必须经过控制器
     *
     * 停靠的解锁只有两个入口：这个按钮，以及"背对天体 + 杆位 ≥ 0.60"（[LandingHold]）。
     * 两者都必须把控制器推到 [SurfacePhase.TAKEOFF] —— 只清 `landedLatched` 的话，
     * 帧循环里控制器仍停在 `DOCKED`，每帧会把船重新摆回 5 m，起不来。
     *
     * ## 100 m 是起飞流程的**终点**，不是航线动作
     *
     * 到 100 m 之后切回 [SurfaceContactMode.FLIGHT]（地板就是 100 m），
     * 若航线还有下一段由自动控制接着飞；没有就停在这里。
     */
    fun requestTakeoff() {
        if (!surfaceApproach.isDocked) {
            flowStage(
                FlowStage.TAKEOFF,
                "REJECT",
                "未停靠（阶段=${surfaceApproach.phase.name}）—— 起飞只能从 5 m 停靠态开始",
            )
            return
        }
        val session = flight
        if (session == null) {
            flowStage(FlowStage.TAKEOFF, "REJECT", "飞行会话未就绪")
            return
        }
        if (!surfaceApproach.beginTakeoff()) {
            flowStage(
                FlowStage.TAKEOFF,
                "REJECT",
                "控制器拒绝 beginTakeoff（阶段=${surfaceApproach.phase.name}）",
            )
            return
        }
        landedLatched = false
        session.haltForwardSpeed()
        session.clampSpeedKmPerSecond(0.001)
        flowStage(
            FlowStage.TAKEOFF,
            "ACCEPT",
            "天体=${landingBodyLabel ?: landedBodyLabel ?: "?"}" +
                " 起点=5m 终点=${formatFixed(SurfaceContactMode.FLIGHT.floorAltitudeM.toFloat())}m",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "LANDING: 起飞 天体=${landingBodyLabel ?: landedBodyLabel ?: "?"} " +
                "→ ${formatFixed(SurfaceContactMode.FLIGHT.floorAltitudeM.toFloat())}m（约 20 s，速度走 max(h/5, 1 m/s)）",
        )
    }

    /**
     * 取消自动降落（玩家中途放弃 / 目标天体丢了解析地形）。
     *
     * 切回 [SurfaceContactMode.FLIGHT]：地板回到 100 m，船可以继续飞。
     * 已经在 5 m 悬停上落住的情况**不归这里** —— 那要靠"背对天体 + 杆位过线"起飞（[LandingHold]）。
     *
     * 停靠态必须**早退**：那里的中止会把 `surfaceMode` 切回 `FLIGHT` 并清掉落点，
     * 而 `surfaceApproach` 仍停在 `DOCKED`（它自己也拒绝取消），于是读数变成
     * "阶段停在地面、模式在飞"——同一份状态两个答案（审查 `module-gap-audit-2026-11-22` #15）。
     * 判据放在 [DockedInputGate.allowsLandingCancel]，与契约层同一个函数，不许在这里另写一份。
     *
     * @param reason 取消原因（只进日志，便于回放时对时间线）
     * @return 是否真的取消了；停靠态 / 本来就没在接近时为 `false`
     */
    private fun cancelLanding(reason: String): Boolean {
        if (surfaceApproach.isDocked) {
            Log.w(
                TAG_EDITOR_HOST,
                "LANDING: 忽略中止接近（$reason）—— 已停靠，离开停靠只有起飞（`landing takeoff` / 驾驶台「起飞」）",
            )
            return false
        }
        if (!landingDescentActive) return false
        surfaceApproach.cancel()
        enterSurfaceMode(SurfaceContactMode.FLIGHT, "取消接近：$reason")
        landingTargetCenterAu = null
        landingTargetTerrain = null
        landingTargetSurfaceRadiusM = 0.0
        // 横距读数随接近一起作废：留着旧值会让航线把"上一段的对准"当成这一次的进展。
        lastSurfaceAlignErrorM = Double.NaN
        Log.i(TAG_EDITOR_HOST, "LANDING: 接近流程取消（$reason）")
        return true
    }

    /**
     * **调试换系 / 摆位前把上一个系的降落状态清干净**（`BUG-0176`）。
     *
     * 产品里没有"停靠中瞬移"的路径，所以 `cancelLanding` 对 `DOCKED` 的拒绝是对的；
     * 但调试指令（`bh` / `arrival` / `surface` / `land` / `planet` / `moon`）会瞬移，
     * 不清就会让 `DOCKED` 与落点**跨系存活**。模拟器实测（2026-11-23）：
     * 恒星 5 m 停靠后直接 `bh`，`landing status` 读成
     * `模式=LANDING 阶段=DOCKED 离地=NaNm 判定=NO_TERRAIN 天体=—`，
     * 接着 `landing start` 用上一个系的天体当落点回"已开始接近"，一帧后又自己退回。
     *
     * 这里只清"降落相关"的宿主状态，不动船位 / 档位 / 姿态 —— 摆位由调用方负责。
     */
    private fun resetLandingForDebugTeleport() {
        val hadLanding = surfaceApproach.isActive || surfaceMode != SurfaceContactMode.FLIGHT
        surfaceApproach.resetForDebugTeleport()
        enterSurfaceMode(SurfaceContactMode.FLIGHT, "调试换系/摆位")
        landingTargetCenterAu = null
        landingTargetTerrain = null
        landingTargetSurfaceRadiusM = 0.0
        landingReading = null
        landingBodyLabel = null
        landingAssessCenterAu = null
        landingAssessNanos = 0L
        landingVerdictLogKey = null
        lastSurfaceAlignErrorM = Double.NaN
        landedLatched = false
        landedBodyLabel = null
        terrainTakeoverLatch.reset()
        // 调试摆位会换天体 / 换经纬度：上一个天体的落点方向不能跨天体存活
        //（否则下一次降落会朝"上一颗星球的某个点"对准）。
        waypointTargetLatitudeDeg = Double.NaN
        waypointTargetLongitudeDeg = Double.NaN
        waypointTargetDirectionLocal = null
        waypointAlignLogNanos = 0L
        resetDescentProfileProbe("调试摆位")
        if (hadLanding) {
            Log.i(
                TAG_EDITOR_HOST,
                "LANDING: 调试换系/摆位，上一个系的降落状态已归零（不再继承天体与阶段）",
            )
        }
    }

    /**
     * **取证悬停**（`landing hover <米>`）：把 [SurfaceApproach] 推到 [SurfacePhase.HOVER]。
     *
     * 状态机侧只有一件事：进 HOVER 阶段。高度怎么走由控制器按 `ReactionSpeedLaw` 每帧推进
     * —— 宿主这里**不摆位**，否则就会出现两套"谁在写船位"的作者
     * （[modular-decoupling.mdc](../../../.cursor/rules/modular-decoupling.mdc) 的"单一所有者"）。
     *
     * 撤出：再发一条 `landing hover <新高度>`，或 `landing cancel`。
     *
     * @param altitudeM 离接触面高度（米，> 0；越界由 [SurfaceApproach.hoverAt] 钳到 5…800 m）
     * @return 一行给人看的结果（拒绝时说清缺哪一条前置）
     */
    private fun setDebugHover(altitudeM: Double): String {
        if (surfaceMode != SurfaceContactMode.LANDING) {
            return "SURFACE-HOVER: 现在不是降落模式（模式=${surfaceMode.name} " +
                "地板=${formatFixed(surfaceMode.floorAltitudeM.toFloat())}m）；" +
                "先 `landing start` 进降落模式再悬停（飞行模式的 100 m 地板会把船顶回去）"
        }
        if (!surfaceApproach.isActive) {
            return "SURFACE-HOVER: 接近流程没有在跑（阶段=IDLE）；先 `landing start` 让它开始，再悬停"
        }
        val applied = surfaceApproach.hoverAt(altitudeM)
            ?: return "SURFACE-HOVER: 拒绝悬停（阶段=${surfaceApproach.phase.name}）—— " +
                "已停靠（先 `landing takeoff`），或高度不是有限值（当前 $altitudeM）"
        Log.i(
            TAG_EDITOR_HOST,
            "SURFACE-HOVER: 悬停目标=${"%.1f".format(Locale.US, applied)}m" +
                (if (applied != altitudeM) "（请求 ${"%.1f".format(Locale.US, altitudeM)}m 被钳住）" else "") +
                "（走限速律连续升降，一帧一步）天体=${landingBodyLabel ?: "?"}",
        )
        return String.format(
            Locale.US,
            "SURFACE-HOVER: 悬停目标=%.1fm 阶段=HOVER 离地=%s（连续升降；A/B 取证：`landing hover 86` / `88`）",
            applied,
            landingReading?.let { formatFixed(it.altitudeM.toFloat()) + "m" } ?: "—",
        )
    }

    /**
     * 一帧的地表接近：把读数喂给 [surfaceApproach]，再按它给的指令摆船位。
     *
     * ## 为什么是"径向 / 切向摆位"而不是改速度向量
     *
     * 速度向量在亚光速档由推力杆每帧重算（`FlightDynamics.step`），写进去的下降速度
     * 下一帧就会被覆盖；而船位（`SystemCruiseState`）是每帧唯一的真值。
     * 直接改船位也保证"下降速度"与 HUD 的速度读数不会互相矛盾（读数反映的是推力杆）。
     *
     * ## 三段各自怎么走
     *
     * | 阶段 | 位移 |
     * | --- | --- |
     * | `APPROACH` / `DESCENT` / `TAKEOFF` | 纯径向：球心距 = 半径 + 接触面高 + 目标离地高 |
     * | `LEVEL` / `SCAN` / `DOCKED` | 径向保持目标高度；扫描段额外沿当地东向漂 [SurfaceApproach.SCAN_SPEED_M_PER_SECOND] |
     * | `HOVER` | 纯径向：朝 `SurfaceApproach.hoverAltitudeM` 走限速律的一步（取证悬停，可升可降） |
     *
     * 接触面高度一律走 [TerrainHeightField.contactHeightM]（水下按海面 0 m）：走 `heightM`
     * 会把船降到 −3 686 m 的海床上（BUG-0150 的同一类坑）。
     *
     * @param live 本帧船位（系内局部，AU）
     * @param deltaSeconds 本帧秒数
     * @return 摆位后的船位；流程结束 / 取消时按相应收尾返回
     */
    /**
     * 对准段允许爬升到的最高离地高度（米）：接近壳的 90%。
     *
     * 为什么以接近壳为上限：壳**以内**就是"已经抵达、由地表接近接管"的状态
     * （`NAV-ARRIVE` 的判据），再往上就退回系内巡航，那已经不是这次接近该做的事。
     * 取 0.9 而不是 1.0 是留一档余量：跨过壳会重新触发导航的到达判定，两个状态机抢所有权。
     *
     * 反解见 [LateralSweepLaw.alignAltitudeM]：横距 2 190 km 只需要约 10.4 km，
     * 只有"半个星球"量级的横距才会用到这个上限。
     *
     * @param bodyRadiusM 天体平均半径（米）
     * @return 上限（米）；半径未知时 `NaN`（控制器据此不爬高）
     */
    private fun alignCeilingAltitudeM(bodyRadiusM: Double): Double {
        if (!bodyRadiusM.isFinite() || bodyRadiusM <= 0.0) return Double.NaN
        val shellAltitudeM =
            bodyRadiusM * (1.0 / sin(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD) - 1.0)
        return shellAltitudeM * ALIGN_CEILING_SHELL_FRACTION
    }

    /**
     * 垂直段剖面探针的复位：清采样记忆，并在真的有过"连续偏慢"时打一行段落结束。
     *
     * 为什么必须有人调它：探针的实测速度是"两次采样之差 ÷ 时间差"。停靠 / 摆位 / 换天体之后
     * 上一帧的时间戳还是旧的，下一次降落的**第一行**会拿几分钟的时间差去除那个高度差
     * ⇒ 秒速被摊成接近 0，直接误报"不动"。所以每个"降落段之外"的入口都要复位。
     *
     * @param segmentReason 谁触发的复位（只进日志，便于反查）
     */
    private fun resetDescentProfileProbe(segmentReason: String) {
        if (descentProfileSlowStreak > 0) {
            Log.i(
                TAG_EDITOR_HOST,
                "LANDING-PROFILE: 段落结束 天体=${landingBodyLabel ?: "?"} " +
                    "连续偏慢=${descentProfileSlowStreak}次 原因=$segmentReason",
            )
        }
        descentProfileLogNanos = 0L
        descentProfilePreviousAltitudeM = Double.NaN
        descentProfilePreviousNanos = 0L
        descentProfileSlowStreak = 0
        descentProfileWindowMaxFrameSeconds = 0.0
        descentProfilePreviousWindowMaxFrameSeconds = 0.0
    }

    /**
     * 垂直段剖面探针（BUG-0207）：每秒一行 `LANDING-PROFILE`，与有没有落点请求无关。
     *
     * ## 为什么放在这里
     *
     * `离地` 的唯一计算处是 [advanceSurfaceApproach]（`SurfaceContact.sample`），
     * 所以探针必须贴着它，不能另算一遍 —— 两个数会不一致（BUG-0207 §3.4 第 1 条就是这个形态）。
     *
     * ## 判据与降噪
     *
     * - 1 Hz：与 `LANDING-ALIGN` 同频，读日志时能逐行对照；帧率 30 fps 时每 30 帧一行。
     * - 只在 `APPROACH` / `LEVEL` 且**目标高度有限**时打：`DOCKED` / 起飞段不打（那是另一条剖面）。
     * - 两次采样隔超过 [DESCENT_PROFILE_STALE_SECONDS] 视为换段（停靠 / 摆位 / 卡帧），
     *   这一帧当首帧，不拿旧时间戳算秒速。
     * - 连续 [DESCENT_PROFILE_ALERT_STREAK] 次"偏慢/不动"才升级成"告警"，复位时把连续次数写出来。
     *
     * @param command 本帧状态机输出（阶段与目标高度）
     * @param altitudeM 本帧离地高度（米，离接触面）
     * @param frameSeconds 本帧时长（秒）；长帧会让"每秒速度"虚高，判定改报"无法判定"
     */
    private fun logDescentProfile(command: SurfaceCommand, altitudeM: Double, frameSeconds: Double) {
        val targetAltitudeM = command.targetAltitudeM
        val sampled = command.phase == SurfacePhase.APPROACH || command.phase == SurfacePhase.LEVEL
        if (!sampled || targetAltitudeM == null) {
            resetDescentProfileProbe("离开垂直段（${command.phase.name}）")
            return
        }
        val now = System.nanoTime()
        // 窗口内最长的一帧：长帧会让"每秒速度"虚高，判定改报"无法判定"。
        if (frameSeconds.isFinite() && frameSeconds > descentProfileWindowMaxFrameSeconds) {
            descentProfileWindowMaxFrameSeconds = frameSeconds
        }
        if (now - descentProfileLogNanos < DESCENT_PROFILE_LOG_INTERVAL_NANOS) return
        descentProfileLogNanos = now

        // 隔太久 ⇒ 中间没在垂直段里（停靠 / 摆位 / 卡帧），这一帧只能当首帧。
        val elapsedSeconds =
            if (descentProfilePreviousNanos == 0L) {
                Double.NaN
            } else {
                val rawSeconds = (now - descentProfilePreviousNanos) / 1_000_000_000.0
                if (rawSeconds <= DESCENT_PROFILE_STALE_SECONDS) rawSeconds else Double.NaN
            }
        if (!elapsedSeconds.isFinite()) {
            // 首帧或换段：清掉旧记忆，避免把上一段的"连续偏慢"带进这一段。
            descentProfileSlowStreak = 0
        }
        val measuredSpeedMps = DescentProfileProbe.measuredSpeedMps(
            previousAltitudeM =
                if (descentProfilePreviousAltitudeM.isFinite()) descentProfilePreviousAltitudeM else null,
            altitudeM = altitudeM,
            deltaSeconds = elapsedSeconds,
        )
        descentProfilePreviousAltitudeM = altitudeM
        descentProfilePreviousNanos = now

        val lawSpeedMps = DescentProfileProbe.lawSpeedMps(
            altitudeM = altitudeM,
            levelAltitudeM = SurfaceApproach.LEVEL_ALTITUDE_M,
        )
        val reading = DescentProfileReading(
            bodyLabel = landingBodyLabel ?: "?",
            phaseLabel = command.phase.name,
            altitudeM = altitudeM,
            targetAltitudeM = targetAltitudeM,
            lawSpeedMps = lawSpeedMps,
            measuredSpeedMps = measuredSpeedMps,
            horizontalSpeedMps = command.lateralSpeedM,
            // 位置在帧末才摆过去 ⇒ 长帧造成的位移会落到下一个窗口，取两代的最大值才算得清。
            frameSeconds = maxOf(
                descentProfileWindowMaxFrameSeconds,
                descentProfilePreviousWindowMaxFrameSeconds,
            ),
        )
        descentProfilePreviousWindowMaxFrameSeconds = descentProfileWindowMaxFrameSeconds
        descentProfileWindowMaxFrameSeconds = 0.0
        val verdict = DescentProfileProbe.verdictOf(reading)
        descentProfileSlowStreak =
            if (verdict == DescentProfileVerdict.TOO_SLOW ||
                verdict == DescentProfileVerdict.NOT_MOVING
            ) {
                descentProfileSlowStreak + 1
            } else {
                0
            }
        val alert = if (descentProfileSlowStreak >= DESCENT_PROFILE_ALERT_STREAK) " 告警=是" else ""
        Log.i(
            TAG_EDITOR_HOST,
            "LANDING-PROFILE: ${DescentProfileProbe.line(reading)}" +
                " 横差=" + (if (lastSurfaceAlignErrorM.isFinite()) {
                    "${"%.1f".format(Locale.US, lastSurfaceAlignErrorM)}m"
                } else {
                    "无请求"
                }) + alert,
        )
        if (descentProfileSlowStreak == DESCENT_PROFILE_ALERT_STREAK) {
            // 只在刚跨过门槛时打一次整段结论：这样"慢"这件事一眼可见，又不会每秒重复。
            FlightTrace.line(TraceChannel.LAND) {
                "剖面告警 连续偏慢=${descentProfileSlowStreak}次 天体=${landingBodyLabel ?: "?"} " +
                    "离地=${formatFixed(altitudeM.toFloat())}m 律速=${formatFixed(lawSpeedMps.toFloat())}m/s " +
                    "实测=${if (measuredSpeedMps.isFinite()) formatFixed(measuredSpeedMps.toFloat()) else "—"}m/s"
            }
        }
    }

    private fun advanceSurfaceApproach(live: SystemCruiseState, deltaSeconds: Float): SystemCruiseState {
        val center = landingTargetCenterAu
        val field = landingTargetTerrain
        val radiusM = landingTargetSurfaceRadiusM
        if (center == null || field == null || !(radiusM > 0.0)) {
            cancelLanding("目标天体的地形不可用")
            return live
        }
        val shipAu = DoubleVec3(live.xAu, live.yAu, live.zAu)
        val sample = SurfaceContact.sample(shipAu, center, radiusM, field)
        // 径向方向与球心距先算：退化判据与摆位都要用，不拿高度场反推方向。
        val dx = shipAu.x - center.x
        val dy = shipAu.y - center.y
        val dz = shipAu.z - center.z
        val distanceAu = sqrt(dx * dx + dy * dy + dz * dz)
        if (distanceAu < DEGENERATE_DISTANCE_AU) {
            cancelLanding("船位与天体中心重合")
            return live
        }
        val siteReady = landingAssessCenterAu == center && landingReading?.canLand == true
        // 落点对准（BUG-0191）：航线给了经纬度时，先把船沿大圆弧横移到落点正上方，
        // 再允许垂直下降。高度保持由 `SurfaceApproach` 的 APPROACH 段负责，
        // 这里只把"还差多远"如实报给状态机（`NaN` = 没有落点请求，行为与改动前一致）。
        val targetDirection = waypointTargetDirectionLocal
        val orbitalRadiusM = radiusM + sample.altitudeM
        val lateralErrorM =
            if (targetDirection != null) {
                GroundTrackAlign.arcDistanceM(sample.directionUnit, targetDirection, orbitalRadiusM)
            } else {
                Double.NaN
            }
        // 遥测路径读的是同一个数（升降段超时的进展判据，BUG-0197）：这里才是它的唯一计算处。
        lastSurfaceAlignErrorM = lateralErrorM
        val telemetry =
            SurfaceTelemetry(
                altitudeM = sample.altitudeM,
                tiltDegrees = currentSurfaceTiltDegrees(sample.directionUnit),
                siteReady = siteReady,
                lateralErrorM = lateralErrorM,
                bodyRadiusM = radiusM,
                alignCeilingM = alignCeilingAltitudeM(radiusM),
            )
        val command = surfaceApproach.step(telemetry, deltaSeconds.toDouble())
        // 全流程证据：降落四段的阶段边沿。这一行是"降落卡在哪一段"的唯一权威 ——
        // 扫描 60 s 超时、摆平一直不达标、下降收尾没锁存，都只能从阶段序列看出来。
        if (command.phase != lastFlowSurfacePhase) {
            val previousPhase = lastFlowSurfacePhase
            lastFlowSurfacePhase = command.phase
            if (command.phase != SurfacePhase.IDLE) {
                flowStage(
                    flowStageOf(command.phase),
                    "ENTER",
                    "from=${previousPhase?.name ?: "无"}" +
                        " 天体=${landingBodyLabel ?: "?"}" +
                        " 离地=${formatFixed(sample.altitudeM.toFloat())}m" +
                        " 倾角=${formatFixed(telemetry.tiltDegrees.toFloat())}°" +
                        " 可落=${if (siteReady) "是" else "否"}" +
                        " 横差=" + (if (lateralErrorM.isFinite()) "${"%.1f".format(Locale.US, lateralErrorM)}m" else "无请求"),
                )
            }
        }
        // ── 垂直段剖面探针（BUG-0207，1 Hz，与有没有落点无关）──────────────────
        // 只在 APPROACH / LEVEL 打：`LANDING-ALIGN` 要求"有落点"，无请求的 `landing start`
        // 那一半从来没日志，这正是上次 0.34 m/s 观察查不出根因的原因。
        logDescentProfile(command, sample.altitudeM.toDouble(), deltaSeconds.toDouble())
        command.skipReason?.let { reason ->
            // 全流程证据：扫描超时是"这一趟落不下去"的常见原因，必须单独一行
            flowStage(
                FlowStage.SURFACE_SCAN,
                "SKIP",
                "原因=${reason.label} 天体=${landingBodyLabel ?: "?"}" +
                    " 离地=${formatFixed(sample.altitudeM.toFloat())}m",
            )
            // 航线在等停靠时，把产品给的原因原样转交给它（下一帧 advanceRoute 读走），
            // 不让原因在这里丢掉（审查 #14）。没有航线时只影响日志。
            pendingApproachAbortReason = reason
            cancelLanding("接近流程放弃（${reason.label}）")
            return live
        }
        // 摆平 / 扫描段：把船底慢慢转到当地水平面（不是瞬间对齐，玩家要看得出在转）。
        if (command.levelAttitude) levelShipTowardLocalHorizon(sample.directionUnit, deltaSeconds)
        // TRACE-PROBE(P18) 落点对准读数（1 Hz）：请求经纬度 vs 当前经纬度 vs 剩余大圆距离。
        if (targetDirection != null &&
            lateralErrorM.isFinite() &&
            (command.phase == SurfacePhase.APPROACH || command.phase == SurfacePhase.LEVEL)
        ) {
            val now = System.nanoTime()
            if (now - waypointAlignLogNanos >= WAYPOINT_ALIGN_LOG_INTERVAL_NANOS) {
                waypointAlignLogNanos = now
                val currentLatitudeDeg = SurfaceGeo.latitudeDegrees(sample.directionUnit)
                val currentLongitudeDeg = SurfaceGeo.longitudeDegrees(sample.directionUnit)
                val sweepCapKmPerSecond =
                    LateralSweepLaw.maxSpeedM(sample.altitudeM, radiusM) / 1000.0
                Log.i(
                    TAG_EDITOR_HOST,
                    "LANDING-ALIGN: 天体=${landingBodyLabel ?: "?"} " +
                        "当前=${"%.3f".format(Locale.US, currentLatitudeDeg)}°N, " +
                        "${"%.3f".format(Locale.US, currentLongitudeDeg)}°E " +
                        "目标=${"%.3f".format(Locale.US, waypointTargetLatitudeDeg)}°N, " +
                        "${"%.3f".format(Locale.US, waypointTargetLongitudeDeg)}°E " +
                        "剩余=${"%.1f".format(Locale.US, lateralErrorM / 1000.0)}km " +
                        "横速=${"%.1f".format(Locale.US, command.lateralSpeedM)}m/s " +
                        "扫掠上限=${"%.1f".format(Locale.US, sweepCapKmPerSecond)}km/s " +
                        "离地=${formatFixed(sample.altitudeM.toFloat())}m " +
                        "对准高度=${command.targetAltitudeM?.let { formatFixed(it.toFloat()) + "m" } ?: "保持"}",
                )
                FlightTrace.line(TraceChannel.LAND) {
                    "落点对准 当前=${"%.3f".format(Locale.US, currentLatitudeDeg)}°N," +
                        "${"%.3f".format(Locale.US, currentLongitudeDeg)}°E " +
                        "目标=${"%.3f".format(Locale.US, waypointTargetLatitudeDeg)}°N," +
                        "${"%.3f".format(Locale.US, waypointTargetLongitudeDeg)}°E " +
                        "剩余=${"%.1f".format(Locale.US, lateralErrorM / 1000.0)}km " +
                        "横速=${"%.1f".format(Locale.US, command.lateralSpeedM)}m/s " +
                        "扫掠上限=${"%.1f".format(Locale.US, sweepCapKmPerSecond)}km/s"
                }
            }
        }
        val targetAltitudeM = command.targetAltitudeM ?: return live
        val baseDirection = DoubleVec3(dx / distanceAu, dy / distanceAu, dz / distanceAu)
        val lateralM = command.lateralSpeedM * deltaSeconds.toDouble()
        val direction =
            if (lateralM > 0.0) {
                if (targetDirection != null) {
                    // 大圆弧精确步进（罗德里格斯旋转）：角度 = 步长 / 半径，末端被剩余角夹住。
                    // 不用线性插值方向向量 —— 大角度下那样会让角速度忽快忽慢（见 GroundTrackAlign）。
                    GroundTrackAlign.stepToward(
                        fromUnit = baseDirection,
                        toUnit = targetDirection,
                        stepM = lateralM,
                        radiusM = orbitalRadiusM,
                    )
                } else {
                    SurfaceGeometry.driftEast(baseDirection, lateralM, orbitalRadiusM)
                        ?: baseDirection
                }
            } else {
                baseDirection
            }
        val groundHeightM = field.contactHeightM(direction.x, direction.y, direction.z)
        val targetDistanceM = radiusM + groundHeightM + targetAltitudeM
        val moved =
            atDirection(
                live = live,
                center = center,
                direction = direction,
                targetDistanceAu = targetDistanceM / SurfaceProximity.METERS_PER_AU,
            )
        if (command.finished && command.phase == SurfacePhase.DOCKED && targetDirection != null) {
            // BUG-0191 的验收读数：落点**实际**到了哪个经纬度，与请求值并排写一行。
            val dockedLatitudeDeg = SurfaceGeo.latitudeDegrees(sample.directionUnit)
            val dockedLongitudeDeg = SurfaceGeo.longitudeDegrees(sample.directionUnit)
            Log.i(
                TAG_EDITOR_HOST,
                "LANDING-ALIGN: 落点到达 天体=${landingBodyLabel ?: "?"} " +
                    "实际=${"%.3f".format(Locale.US, dockedLatitudeDeg)}°N, " +
                    "${"%.3f".format(Locale.US, dockedLongitudeDeg)}°E " +
                    "请求=${"%.3f".format(Locale.US, waypointTargetLatitudeDeg)}°N, " +
                    "${"%.3f".format(Locale.US, waypointTargetLongitudeDeg)}°E " +
                    "残差=${"%.1f".format(Locale.US, lateralErrorM)}m",
            )
            FlightTrace.line(TraceChannel.LAND) {
                "落点到达 实际=${"%.3f".format(Locale.US, dockedLatitudeDeg)}°N," +
                    "${"%.3f".format(Locale.US, dockedLongitudeDeg)}°E " +
                    "请求=${"%.3f".format(Locale.US, waypointTargetLatitudeDeg)}°N," +
                    "${"%.3f".format(Locale.US, waypointTargetLongitudeDeg)}°E " +
                    "残差=${"%.1f".format(Locale.US, lateralErrorM)}m"
            }
        }
        if (command.finished) onSurfaceApproachFinished(command, targetAltitudeM)
        return moved
    }

    /**
     * 流程收尾：停靠到位 / 起飞到位。
     *
     * 两件事**分开**处理（2026-11-20 拍板 §2.5.1）：停靠是"停在 5 m，等玩家按起飞"，
     * 起飞到位是"切回飞行地板 100 m 并清掉目标，交回自动控制"。
     *
     * @param command 本帧指令（阶段决定走哪一支）
     * @param altitudeM 本帧摆到的离地高度（米，只进日志）
     */
    private fun onSurfaceApproachFinished(command: SurfaceCommand, altitudeM: Double) {
        when (command.phase) {
            SurfacePhase.DOCKED -> {
                flowStage(
                    FlowStage.DOCKED,
                    "OK",
                    "天体=${landingBodyLabel ?: "?"}" +
                        " 离地=${formatFixed(altitudeM.toFloat())}m（输入全锁，等起飞）",
                )
                // 这条日志必须与**实际闸门**一一对应（审查 #6 的教训：以前写"输入全锁"，
                // 而那时产品里一处都没接）。现在的两道闸是：
                //   ① `FlightSession.inputFilter = DockedInputGate.apply`：杆位 / 姿态清零、前进速度保持；
                //   ② `DockedShipOperations`：档位 / 跃迁 / 导航 / 再降落一律拒绝。
                Log.i(
                    TAG_EDITOR_HOST,
                    "LANDING: 已停靠 天体=${landingBodyLabel ?: "?"} " +
                        "离地=${formatFixed(altitudeM.toFloat())}m" +
                        "（DockedInputGate 已清零杆位/姿态并保持前进速度；" +
                        "ShipOperations 拒绝档位/导航/再降落，升不到跃迁档；" +
                        "解锁=「起飞」或背对天体推杆）",
                )
                // TRACE-PROBE(P15) 停靠到位（航线事件之外的独立计数点）。
                FlightTrace.event(TraceChannel.LAND, TraceCounters.LAND_DOCKED) {
                    "停靠 天体=${landingBodyLabel ?: "?"} 离地=${formatFixed(altitudeM.toFloat())}m"
                }
                // 落点请求已兑现：清掉目标方向，免得后续起飞段再拿它做对准。
                // 经纬度读数保留到下一次 `requestWaypointApproach`（只用于复查）。
                waypointTargetDirectionLocal = null
            }
            SurfacePhase.IDLE -> {
                enterSurfaceMode(SurfaceContactMode.FLIGHT, "起飞到位")
                landingTargetCenterAu = null
                landingTargetTerrain = null
                landingTargetSurfaceRadiusM = 0.0
                waypointTargetDirectionLocal = null
                flowStage(
                    FlowStage.FLIGHT_RESUME,
                    "OK",
                    "离地=${formatFixed(altitudeM.toFloat())}m 地板=${formatFixed(SurfaceContactMode.FLIGHT.floorAltitudeM.toFloat())}m" +
                        "（起飞到位，交回自动控制）",
                )
                Log.i(
                    TAG_EDITOR_HOST,
                    "LANDING: 起飞到位 离地=${formatFixed(altitudeM.toFloat())}m，交回自动控制",
                )
            }
            else -> Unit
        }
    }

    /**
     * **停靠恢复的第二步**（`P4-D6d-2` / 审查 S4）：把接近控制器推到 `DOCKED`。
     *
     * ## 为什么要分两步
     *
     * 帧循环的顺序是"先推进接近流程、再评估脚下天体"（这样盘面读数不过期）。而恢复
     * 时目标天体还没评估出来，第一帧推进就会判"地形不可用"并取消接近。
     * 所以：存档解析时**只置模式与标志**，等本帧评估把 [landingTargetCenterAu] 填上之后
     * 才调这里。之后的一切（5 m 保持、输入闸、起飞解锁）与正常降落到位完全相同。
     *
     * ## 超时为什么必须有
     *
     * 存档里的位置若在新版本里解析不出地形（生成器配方变了 / 天体被删），
     * 停在 `LANDING` 会让船被钉在 5 m 且 `landing takeoff` 之前什么也做不了。
     * 超时退回飞行模式（100 m 地板），并把原因写清楚。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun advanceRestoreDocked(deltaSeconds: Float) {
        if (deltaSeconds.isFinite() && deltaSeconds > 0f) restoreDockedElapsedSeconds += deltaSeconds
        val hasTarget =
            landingTargetCenterAu != null &&
                landingTargetTerrain != null &&
                landingTargetSurfaceRadiusM > 0.0
        if (hasTarget) {
            if (!surfaceApproach.restoreDocked()) {
                // 已经有接近流程在跑（理论上不会：恢复发生在读档后、玩家操作前）。
                // 这时**不要**硬改阶段 —— 让正在跑的那条流程自己走完，只把标志清掉。
                restoreDockedPending = false
                restoreDockedElapsedSeconds = 0f
                Log.w(
                    TAG_EDITOR_HOST,
                    "LANDING: 停靠恢复放弃 —— 接近流程已在进行（阶段=${surfaceApproach.phase.name}），不覆盖",
                )
                return
            }
            restoreDockedPending = false
            restoreDockedElapsedSeconds = 0f
            landedLatched = true
            val altitude = landingReading?.altitudeM
            Log.i(
                TAG_EDITOR_HOST,
                "LANDING: 停靠状态已恢复 天体=${landingBodyLabel ?: "?"} " +
                    "离地=${if (altitude != null && altitude.isFinite()) formatFixed(altitude.toFloat()) else "?"}m " +
                    "阶段=${surfaceApproach.phase.name}（来自存档 docked=1；" +
                    "解锁=「起飞」或背对天体推杆）",
            )
            return
        }
        if (restoreDockedElapsedSeconds < RESTORE_DOCKED_TIMEOUT_SECONDS) return
        restoreDockedPending = false
        restoreDockedElapsedSeconds = 0f
        enterSurfaceMode(SurfaceContactMode.FLIGHT, "恢复停靠超时")
        landedLatched = false
        Log.w(
            TAG_EDITOR_HOST,
            "LANDING: 停靠恢复超时（${RESTORE_DOCKED_TIMEOUT_SECONDS}s 内没解析到脚下天体地形）" +
                "→ 退回飞行模式（地板=${formatFixed(surfaceMode.floorAltitudeM.toFloat())}m）",
        )
    }

    /**
     * 当前船体相对当地水平面的倾角（度）。
     *
     * 船体姿态 `A` 作用在 `+Y` 上得到"船体上方"（`FlightState.upDirection`）；
     * 摆平的目标是 `A·(+Y) = 天顶`，所以两者点积就是倾角。
     *
     * @param upUnit 当地天顶（系内局部 = 天体固定系，单位方向）
     * @return `[0, 180]` 度；没有会话时按 0 处理（不把流程卡在摆平段）
     */
    private fun currentSurfaceTiltDegrees(upUnit: DoubleVec3): Double {
        val session = flight ?: return 0.0
        val up = session.state.value.upDirection()
        val shipUp = DoubleVec3(up.x.toDouble(), up.y.toDouble(), up.z.toDouble())
        return SurfaceGeometry.tiltDegrees(shipUp, upUnit)
    }

    /**
     * 把船体慢慢转到"船底对当地水平面"的姿态。
     *
     * 用指数逼近（时间常数 [LEVEL_ATTITUDE_TAU_SECONDS]）而不是一步到位：
     * 一步到位会在摆平段第一帧看到船体瞬间跳一下，而玩家这时正盯着地面。
     *
     * @param upUnit 当地天顶（单位方向）
     * @param deltaSeconds 本帧秒数
     */
    private fun levelShipTowardLocalHorizon(upUnit: DoubleVec3, deltaSeconds: Float) {
        val session = flight ?: return
        if (!(deltaSeconds > 0f)) return
        val target = GroundSkyOrientation.leveledShipAttitude(upUnit)
        val current = session.state.value.shipAttitude
        val fraction =
            (1.0 - exp(-deltaSeconds.toDouble() / LEVEL_ATTITUDE_TAU_SECONDS)).toFloat()
        if (fraction <= 0f) return
        session.resetShipAttitude(FlightQuat.slerp(current, target, fraction))
    }

    /**
     * 把船位沿**指定方向**摆到指定的球心距上（双精度，不经过 Float 投影）。
     *
     * @param live 兜底船位：目标距离非有限时原样返回它
     * @param center 目标天体中心（AU）
     * @param direction 从中心指向目标的单位方向（系内局部）
     * @param targetDistanceAu 目标球心距（AU）
     * @return 摆好之后的船位
     */
    private fun atDirection(
        live: SystemCruiseState,
        center: DoubleVec3,
        direction: DoubleVec3,
        targetDistanceAu: Double,
    ): SystemCruiseState {
        if (!targetDistanceAu.isFinite()) return live
        return SystemCruiseState(
            xAu = center.x + direction.x * targetDistanceAu,
            yAu = center.y + direction.y * targetDistanceAu,
            zAu = center.z + direction.z * targetDistanceAu,
        )
    }

    /**
     * 送进 HUD / 驾驶台的**降落读数**：按最近一次评估成形（界面只负责画）。
     *
     * 永远非 null：没有地形时也要让按钮显示"下方没有可降落的陆地"，
     * 否则面板上会出现"按钮凭空消失"，玩家无法判断是没有地形还是界面坏了。
     */
    private fun currentLandingReadout(): LandingReadout {
        val reading = landingReading
            ?: return LandingReadout(
                verdict = LandingSite.Verdict.NO_TERRAIN,
                altitudeM = Double.NaN,
                slopeDegrees = Double.NaN,
                roughnessM = Double.NaN,
                bodyName = "",
                descending = landingDescentActive,
                docked = surfaceApproach.isDocked,
                takingOff = surfaceApproach.phase == SurfacePhase.TAKEOFF,
            )
        return LandingReadout(
            verdict = reading.verdict,
            altitudeM = reading.altitudeM,
            slopeDegrees = reading.slopeDegrees,
            roughnessM = reading.roughnessM,
            bodyName = landingBodyLabel ?: "",
            descending = landingDescentActive,
            docked = surfaceApproach.isDocked,
            takingOff = surfaceApproach.phase == SurfacePhase.TAKEOFF,
        )
    }


    /**
     * `light intensity <0..8|auto>`：临时覆盖平行光强度（`null` = 回到自动）。
     *
     * @return 一行结果
     */
    private fun setSystemLightIntensityLine(intensity: Float?): String {
        systemLightIntensityOverride = intensity
        return if (intensity == null) {
            "已恢复按光度 / 距离自动算（下一帧写入）"
        } else {
            String.format(Locale.US, "强度已固定为 %.2f（下一帧写入；`light intensity auto` 恢复）", intensity)
        }
    }

    /**
     * `light dir <方位°> <仰角°|auto>`：把光的方向固定到某个天球方向（`null` = 跟随恒星）。
     *
     * 用途见 [DebugCommand.SetSystemLightDirection]：标定平行光的**方向轴向**、
     * 拍"有侧光"的舱内截图。
     *
     * @return 一行结果
     */
    private fun setSystemLightDirectionLine(azimuthDegrees: Float?, elevationDegrees: Float?): String {
        if (azimuthDegrees == null) {
            systemLightDirectionOverride = null
            return "光的方向已恢复跟随恒星（下一帧写入）"
        }
        val direction = stageDirectionOfAzimuthElevation(azimuthDegrees, elevationDegrees ?: 0f)
        systemLightDirectionOverride = direction
        return String.format(
            Locale.US,
            "光的方向已固定到 方位=%.0f° 仰角=%.0f° ⇒ (%.2f, %.2f, %.2f)（`light dir auto` 恢复）",
            azimuthDegrees,
            elevationDegrees ?: 0f,
            direction.x,
            direction.y,
            direction.z,
        )
    }

    /**
     * 方位角 / 仰角 → **Stage 天球方向**（方位 0 = 正前方 −Z、+90 = 右手边 +X）。
     *
     * 与 HUD 的方位角同一套符号（`hud azimuth` 的注释），这样两条指令的读数能直接对照。
     *
     * @param azimuthDegrees 方位角（度）
     * @param elevationDegrees 仰角（度，正 = 上）
     * @return 单位方向
     */
    private fun stageDirectionOfAzimuthElevation(azimuthDegrees: Float, elevationDegrees: Float): Vec3 {
        val azimuth = Math.toRadians(azimuthDegrees.toDouble())
        val elevation = Math.toRadians(elevationDegrees.toDouble())
        val horizontal = kotlin.math.cos(elevation)
        return Vec3(
            (kotlin.math.sin(azimuth) * horizontal).toFloat(),
            kotlin.math.sin(elevation).toFloat(),
            (-kotlin.math.cos(azimuth) * horizontal).toFloat(),
        )
    }

    /**
     * 标定物的**默认**摆位：玩家正前方 [NAV_ANCHOR_DEFAULT_FORWARD_M] 米、眼高下方
     * [NAV_ANCHOR_DEFAULT_BELOW_EYE_M] 米。
     *
     * ## 为什么是这个高度
     *
     * 四个虚拟面板在眼高 ±20° 上铺开，标定物必须**避开它们**：0.8 m 外、低 0.28 m
     * 对应仰角约 −19°，正好在面板下缘之下（实测面板下缘 ≈ −20°）。同时导航球的
     * 准星在"模型所在的水平面"上，因此会落在视野下方约 20° 处 —— 略微低头就能看全，
     * 不会整天挡在正前方。
     *
     * 水平方向只取头朝向在**水平面**上的投影（忽略俯仰）：玩家低头调平板时再放标定物，
     * 不该把模型摆到地上。
     *
     * @param viewer 当前观察者位姿
     */
    private fun defaultNavAnchorPosition(viewer: HudViewerPose): Vec3 {
        val horizontal =
            Vec3(viewer.forward.x, 0f, viewer.forward.z).normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        return viewer.eyeM +
            horizontal * NAV_ANCHOR_DEFAULT_FORWARD_M +
            Vec3.UP * (-NAV_ANCHOR_DEFAULT_BELOW_EYE_M)
    }

    /**
     * 某个槽位的实体名（日志 / 调试用）。
     *
     * @param slot 槽位
     */
    private fun hudSlotEntityName(slot: HudPanelSlot): String = "$HUD_PANEL_ENTITY_PREFIX${slot.name}"

    /**
     * 建四条"门框"竖线与每组方形光效（幂等；随面板一起建）。
     *
     * ## 为什么竖线必须是独立实体
     *
     * 面板是滑进滑出这条线的，线本身**不能跟着动**。画在面板贴图里就会一起平移，
     * 看起来只是面板上的一道装饰杠（2026-11-04 之前的实现就是这样）。
     *
     * ## 为什么光效也预先建好
     *
     * 它们只在伸出那 0.26 s 里可见，但实体 / 材质可以长期挂着（网格共享、
     * 材质不带贴图）：真正贵的 `createWithMeshModel` 只在共享网格上发生一次（KB 06 §7.4）。
     * 反过来"第一次展开才建"会让第一次展开卡半秒。
     *
     * @param content 场景内容容器
     */
    private fun ensureHudPortalDecor(content: SpatialViewContent) {
        if (hudEdgeLines.isNotEmpty()) return
        HudPanelSlot.entries.forEach { slot ->
            val line = HudSolidQuadEntity.create(content, "${HUD_EDGE_LINE_ENTITY_PREFIX}${slot.name}")
            if (line != null) hudEdgeLines[slot] = line
            val glows = ArrayList<HudSolidQuadEntity>(HUD_PORTAL_GLOW_COUNT)
            for (index in 0 until HUD_PORTAL_GLOW_COUNT) {
                val glow =
                    HudSolidQuadEntity.create(
                        content,
                        "${HUD_PORTAL_GLOW_ENTITY_PREFIX}${slot.name}_$index",
                    ) ?: continue
                glows.add(glow)
            }
            hudPortalGlows[slot] = glows
        }
        Log.i(
            TAG_EDITOR_HOST,
            "HUD: 门框竖线已挂上 ${hudEdgeLines.size}/4 光效实体会=${hudPortalGlows.values.sumOf { it.size }}",
        )
    }

    /**
     * 取收起态图标实体（必要时补建；幂等）。
     *
     * 图标**按需创建**而不是开机就建：绝大多数时间面板是展开的，
     * 多挂一个隐藏实体就多一份渲染资源；首次收起时补建的代价只有一次。
     * 它贴在**球的位置**：收起后玩家要能在一个固定、可预期的方向找到入口。
     *
     * @param content 场景内容容器
     * @return 图标句柄；网格 / 材质建不出来时 `null`（此时只能靠 `hud expand` 展开）
     */
    private fun ensureHudIcon(content: SpatialViewContent): HudPanelEntity? {
        hudIcon?.let { return it }
        val side = HudPanelSpec.collapsedIconMeters()
        val created = HudPanelEntity.create(content, HUD_ICON_ENTITY_NAME, side, side) ?: return null
        val pose = hudHubPose ?: hudDeckHubPose(currentViewerPose().eyeM, hudDeckAzimuthDegrees)
        created.applyPose(pose, side, side)
        created.setVisible(false)
        hudIcon = created
        return created
    }

    /** 当前观察者位姿（头姿没到 / 平台给零值占位时退回"眼高 + Stage 正前方"）。 */
    private fun currentViewerPose(): HudViewerPose {
        val source = headPose
        val head = source?.current()
        if (head == null || source?.lastReadUsedFallbackPosition == true) {
            return HudViewerPose(eyeM = eyePositionM, forward = Vec3.FORWARD, up = Vec3.UP)
        }
        // 头显没给 roll，上方向一律取世界 +Y：文字保持竖直，不会跟着歪头乱躺
        return HudViewerPose(eyeM = head.positionM, forward = head.forward, up = Vec3.UP)
    }

    /**
     * 本帧**判档**用的眼位 / 前向采样，附带「是否可信」。
     *
     * 与 [currentViewerPose] 分开：那个给 HUD 用，缺数据时退回"原点 + 正前方"是为了
     * **画出来**；判档拿同一个兜底值会**真的关掉舷窗 Portal**（C 档），
     * 玩家看到的是窗里星空整片消失（BUG-0054）。所以这里把"用了兜底"显式带出来，
     * 由 `cullInactiveWindows` 决定"这一帧不判档、全部按 A 档"。
     *
     * 不可信的三种来源：头姿源没起来（`current()` 为 null）、平台给零值占位
     * （`lastReadUsedFallbackPosition`）、读取异常（同样落到 null）。
     *
     * 这只约束**降档**：兜底眼位用于摆位（`followEye` / `updateFaceSide`）是无害的，
     * 别把这条判断挪过去，否则启动帧窗里会没有星空。
     *
     * ## 调试注入（`render trust drop`）
     *
     * 第四种来源是**人为注入**（[DebugCommand.DropEyeTrustSample]）：模拟器头姿一直有效，
     * 造不出"单帧丢失"，所以"分级停用 → 防抖恢复"只能靠它跑一遍。
     * 注入只作用于**一帧**，下一帧自动清掉 —— 正好是我们要防的那种毛刺。
     *
     * @return 眼位（米，Stage 坐标）· 前向（单位化）· 可信标记
     */
    private fun activityPoseSample(): ActivityPoseSample {
        if (dropEyeTrustOnce) {
            // 单帧注入：清标记在这里做，保证只影响这一帧（下一帧起恢复真实采样）
            dropEyeTrustOnce = false
            return ActivityPoseSample(eyeM = eyePositionM, forward = Vec3.FORWARD, trusted = false)
        }
        val source =
            headPose
                ?: return ActivityPoseSample(
                    eyeM = eyePositionM,
                    forward = Vec3.FORWARD,
                    trusted = false,
                )
        val head = source.current()
        if (head == null || source.lastReadUsedFallbackPosition) {
            return ActivityPoseSample(eyeM = eyePositionM, forward = Vec3.FORWARD, trusted = false)
        }
        return ActivityPoseSample(eyeM = head.positionM, forward = head.forward, trusted = true)
    }

    /**
     * 面板独有的读数（表面接触 / 干扰 / 本系信息 / 行星行 / 方位）。
     *
     * 全部在**本帧**取：面板只读不判 —— 任何"面板自己再判一次"的写法都会与飞行状态脱节。
     *
     * @param session 飞行会话（读锁定目标 / 干扰 / 星体表）
     * @param planetRows 本系行星行（已由 [hudPlanetRowsCached] 排好序）
     * @param texts 界面语言文案（只影响**面板自己拼的那几段**：离面高度）
     */
    private fun hudExtrasOf(
        session: FlightSession,
        planetRows: List<HudPlanetRow>,
        texts: ReadoutTexts,
    ): HudPanelExtras {
        val target = session.warpTarget()
        val system = arrivedSystem
        // 只有"窗外那张窗面已经是它"时才报名字（进了曲壳带 / 进了干扰范围）。
        // 否则本系里半角最大的永远是主星，全天候写「天体=太阳」只是噪声；
        // 反过来，贴着月面却写「视野内没有贴近的天体」正是 BUG-0064 报的那个矛盾。
        val nearbyBodyLabel =
            contactBodyLabel?.takeIf { surfaceHandover.isActive || session.surfaceInterference }
        return HudPanelExtras(
            contactBodyLabel = nearbyBodyLabel,
            contactHalfAngleDegrees = contactHalfAngleDegrees,
            contactAltitudeText =
                nearbyBodyLabel?.let { texts.hudContactAltitude(contactAltitudeM) },
            interference = session.surfaceInterference,
            escapeConeAligned = session.escapeConeAligned,
            // 行星与矮行星分开计数：HUD 直接写"13 行星"会把谷神星 / 冥王星也当行星，
            // 这是玩家能当场核对出来的错误（见 `PlanetKind.DWARF_PLANET` 的注释）
            planetCount = system?.planets?.count { it.kind != PlanetKind.DWARF_PLANET },
            dwarfPlanetCount = system?.planets?.count { it.kind == PlanetKind.DWARF_PLANET } ?: 0,
            moonCount = system?.moons?.size ?: 0,
            lockedOrbitText = target?.orbitalRadiusAu?.let { texts.targetDistance(orbitDistanceOf(it)) },
            systemLabel = system?.let { texts.hudSystemCenterLabel(it) },
            planetRows = planetRows,
            azimuthDegrees = hudDeckAzimuthDegrees,
            approachBlocked = session.structureApproachBlocked,
            // 航线读数（缺口 #16）：进度与跳过原因原先只有平板看得到。
            // 草稿航点数取自 `routeDraftState`（同一个只读入口），用于"加了航点为什么船不动"
            route = hudRouteReadoutOf(routeRunInfo, routeDraft.waypointCount),
        )
    }

    /**
     * 本系行星行（带缓存）。
     *
     * 排序每帧做也没错，但 60 Hz × 每次一个 `sortedWith` 是纯垃圾。
     * 缓存键 = **本系星体 id 列表** + 锁定目标 id + **界面语言**：
     * 前两样不变且语言没换时行内容必然不变，而星体的方向 / 距离每帧都在变，不能拿它们参与比较。
     * 语言必须进缓存键 —— 否则切到 English 后这几行会一直沿用上一次渲染的中文。
     *
     * @param session 飞行会话
     * @param texts 界面语言文案（行星类型与轨道距离都跟着它变）
     * @return 0..3 行（锁定优先、其余按轨道由近到远）
     */
    private fun hudPlanetRowsCached(session: FlightSession, texts: ReadoutTexts): List<HudPlanetRow> {
        val bodies = session.systemBodyList()
        val lockedId = session.warpTarget()?.id
        val cachedIds = hudCachedBodyIds
        val sameBodies =
            cachedIds.size == bodies.size &&
                bodies.indices.all { index -> bodies[index].id == cachedIds[index] }
        if (sameBodies && lockedId == hudCachedLockedId && texts.language == hudCachedReadoutLanguage) {
            return hudCachedPlanetRows
        }
        val rows = hudPlanetRows(bodies, lockedId, texts = texts)
        hudCachedBodyIds = bodies.map { body -> body.id }
        hudCachedLockedId = lockedId
        hudCachedReadoutLanguage = texts.language
        hudCachedPlanetRows = rows
        return rows
    }


    /**
     * 离面高度的读数文本。
     *
     * 三档单位（米 / 千米 / AU）而不是一律用米：贴地时 `120 m` 是玩家要的精度，
     * 而 1 万公里外写成 `10000000 m` 既难读也放不进面板那一行。
     *
     * @param altitudeM 离地高度（米，可为负 = 已在地形内部）
     */
    private fun formatContactAltitude(altitudeM: Double): String =
        when {
            altitudeM >= METERS_PER_AU * 0.01 ->
                String.format(Locale.US, "离面 %.3f AU", altitudeM / METERS_PER_AU)
            altitudeM >= 1_000.0 -> String.format(Locale.US, "离面 %.1f km", altitudeM / 1_000.0)
            else -> String.format(Locale.US, "离面 %.0f m", altitudeM)
        }

    /**
     * 每帧推进导航球（第三层虚拟数据）：抓握 → 标定物的位姿 → 实体变换。
     *
     * ## 谁决定什么
     *
     * | 量 | 来源 |
     * | --- | --- |
     * | 球心 | [navAnchorPositionM]（标定位置；默认摆位 / 玩家拖动 / 调试指令） |
     * | 球面朝向（准星 / 模型） | [navAnchorAttitude] = `Δ`（**只在抓握调整时变**，不跟操控轮盘） |
     * | 球面朝向（逃逸圈） | `state.skyRotation` = `R`（圈轴在天球坐标里，ADR-0015 §4.3） |
     * | 球半径 | 平板设置（[NavSphereSettings.radiusM]） |
     * | 逃逸圈 | 飞行域给的"背离最近天体"**天球**方向（[lastEscapeAxisStageDirection]） |
     *
     * ## 为什么准星/模型不取天球船头 `A·(−Z)`
     *
     * 房间是飞船的舱室，`房间 ↔ 飞船 ↔ 标定物`刚性绑定。推杆转向时飞船不转、窗外的宇宙转
     * （天球按 `R` 转），所以房间里的模型**也不该转**。详见 [navAnchorAttitude] 的说明。
     *
     * ## 拖动时为什么只写 `Δ`
     *
     * 负责人的语义是"以模型的姿态为整个飞船的姿态"：抓住模型转 = 重新标定飞船的安装角。
     * 拆分之后这句话有了精确形式 —— **只改 `Δ`，`R` 不动**，`A = R⁻¹Δ` 自动跟着变
     * （`setModelAttitude`）。抓握写 `A` 会把轮盘累积的航向一起覆写掉，那是 BUG-0035。
     *
     * ## 抓握判据
     *
     * 握持键按住 + 指针指着模型；且
     *
     * - **必须显示标定物**（隐藏时不可抓，负责人要求）；
     * - **飞船必须停稳**（线速度与角速度都≈0，[FlightState.isStationary]）——
     *   飞行中允许抓会让"一边转向一边重标定"把姿态真值拧乱；
     * - HUD 中央球没被抓着（两颗球不能同时被同一个握持键拖走）。
     *
     * @param session 飞行会话（拖动时写姿态）
     * @param state 本帧飞行状态（判断是否停稳）
     */
    private fun updateNavSphere(session: FlightSession, state: FlightState) {
        val rig = navSphereRig ?: return
        val anchorPosition = navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose())
        navAnchorPositionM = anchorPosition
        // 模型朝向取**它自己的**标定值：拖动本帧产生的新值在下面写回，
        // 下一帧读回来 —— 不跟天球船头（`A·(−Z)`），否则轮盘一转模型就拧。
        val pose = ShipAnchorPose(positionM = anchorPosition, attitude = navAnchorAttitude)

        // 停稳才让抓：`isStationary` 同时卡线速度与三轴角速度（负责人 2026-11-04 的选择）
        val gripHeld =
            anchorGripAllowed(
                gripPressed =
                    navAnchorGripOverride ||
                        (hudControllerRay.gripSignalSeen() && hudControllerRay.gripHeld()),
                anchorVisible = navSphereSettings.anchorVisible,
                shipStationary = state.isStationary(),
                hubGrabbed = hudHubGrab.grabbed,
            )
        val pointer =
            controllerRayOf()?.let { AnchorRay(originM = it.originM, direction = it.direction) }
        val dragged = navAnchorDrag.update(pointer, pose, gripHeld)
        if (dragged != null) {
            navAnchorPositionM = dragged.positionM
            navAnchorAttitude = dragged.attitude
            // 抓握 = 重新标定模型在房间里的安装角 ⇒ 只写 `Δ`，`R`（窗外星空）不动，
            // `A = R⁻¹Δ` 自动跟着变。这就是 BUG-0035 的修法（ADR-0015 §2.3 ②）。
            session.setModelAttitude(dragged.attitude)
        }
        if (navAnchorDrag.grabbed != navAnchorGrabLogged) {
            navAnchorGrabLogged = navAnchorDrag.grabbed
            Log.i(
                TAG_EDITOR_HOST,
                if (navAnchorDrag.grabbed) {
                    "NAV 抓住标定物 · ${navStatusLine()}"
                } else {
                    "NAV 松开标定物 · ${navStatusLine()}"
                },
            )
        }

        // 写回后的**飞行**姿态（拖动那一帧已经生效；不拖动时等于入参）。
        // 注意：这里之后的 `latest` 只用来算飞行数值（船头对准判定），
        // 不再用于模型朝向 —— 模型读 [navAnchorAttitude]。
        val latest = session.state.value
        // 逃逸圈轴是**天球坐标**（`SystemSkyFromCruise.stageDirectionOf` 的返回值，名字里的
        // "stage" 是旧称）。所以圈用 `skyRotation` 摆位，船头判定用 `A·(−Z)`：
        // 两边同在宇宙坐标系，`dot(A·(−Z), c)` 与 `dot(Δ·(−Z), R·c)` 恒等（ADR-0015 §2.5）。
        val escapeAxis = lastEscapeAxisStageDirection
        val halfAngleDegrees = (SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2.0).toFloat()
        // 目标标记：本阶段只有一个"当前锁定目标"（`session.warpTarget()`）。
        // `stronglyLocked = true` 是当前数据模型的局限 —— 会话里**没有**"用户强锁 / 自动锁定"
        // 的区分字段，而这个目标就是飞船当前锁定的那一个。多目标阶段必须改成
        // "每个目标由会话给出自己的标记"，否则权重里那 21 分会平摊到所有目标上。
        val targetMarkers =
            listOfNotNull(
                // 导航球上的标记只报"玩家锁的那座天文结构"：航点下潜会把飞行目标换成
                // 下一级子结构（团 → 星系 → 行星系），标记若跟着换，球上那一点会在
                // 途中改名换位，读起来像锁定丢了（2026-11-15）。
                (session.navigationTarget() ?: session.warpTarget())?.let { target ->
                    NavTargetMarker(
                        id = target.id,
                        name = target.name,
                        directionSky = target.direction.normalized(),
                        distanceLightYears = target.distanceLightYears,
                        stronglyLocked = true,
                    )
                },
            )
        lastNavTargetMarkers = targetMarkers
        // 锁定读数（准星右侧两行）：与标记**同源**（同一份 `targetMarkers`），
        // 所以"球上那一点"与"右边那行字"不可能指向两个目标。
        // 距离文本复用 HUD 的 `targetDistanceTextOf`：星体给轨道 / 观测口径，结构给光年。
        val readoutTarget = session.navigationTarget() ?: session.warpTarget()
        val targetReadout =
            navTargetReadoutOf(
                markers = targetMarkers,
                distanceTextOf = { readoutTarget?.let(::targetDistanceTextOf) },
                shortNameOf = { name ->
                    // 准星右侧那半行也是**渲染**：虚拟名压成坐标 + 序号，真实名按界面语言映射。
                    // 顺序固定：先压短（中文规则里的 `(虚拟)未知` 前缀要在压缩时才认得出），再翻译。
                    readoutTextsOf(languageSettings.language)
                        .displayName(VirtualDesignation.shortDisplayNameOf(name))
                },
            )
        val targetVisibleHalfAngle = navSphereSettings.targetVisibleHalfAngleDegrees
        val targetBadges =
            navTargetBadges(
                markers = targetMarkers,
                // `A`（船体 → 天球）：指向箭头要的是"目标相对船头在哪"，
                // 与准星同一个变换（ADR-0015 §2.2），不是 `Δ` 也不是 `R`。
                headingSky = latest.shipAttitude,
                visibleHalfAngleDegrees = targetVisibleHalfAngle,
            )
        lastNavTargetBadges = targetBadges
        // 准星下方提示（`跃迁准备` / `跃迁升级 x 秒`）：判定在 `navsphere.NavWarpHint` 里做（纯函数，
        // JVM 可测），这里只负责把飞行事实喂进去、把结构化结果映射成一行本地化的字。
        //
        // 口径（负责人 2026-11-25 拍板）：
        // - `x` = **充能剩余**，不是"距下一档总量"；
        // - "准星圈" = 指向环外沿 5.2°（`NavSphereSpec.WARP_HINT_RING_DEGREES`）。
        val warpStatus = session.warp.status()
        val warpHintTexts = readoutTextsOf(languageSettings.language)
        val warpHintDecision =
            navWarpHintOf(
                hasLockedTarget = readoutTarget != null,
                offAxisDegrees =
                    readoutTarget?.let { target ->
                        angularDistanceDegrees(latest.headingDirection(), target.direction).toDouble()
                    },
                warpPhase = warpStatus.phase,
                tierIsJump = session.tier().isJump,
                chargeSecondsLeft =
                    if (warpStatus.phase == WarpPhase.CHARGING) {
                        (warpStatus.totalSeconds - warpStatus.elapsedSeconds).toDouble()
                    } else {
                        null
                    },
                dockedOrSurfaceApproach =
                    session.dockedStructureId != null || surfaceApproach.phase != SurfacePhase.IDLE,
                overlayVisible = true,
            )
        val warpHint =
            warpHintDecision?.let { decision ->
                NavWarpHint(
                    text =
                        when (decision.kind) {
                            WarpHintKind.READY -> warpHintTexts.warpHintReady()
                            WarpHintKind.TIER_UP ->
                                warpHintTexts.warpHintTierUp(decision.secondsLeft ?: 0)
                        },
                )
            }
        val renderState =
            NavSphereRenderState(
                centerM = navAnchorPositionM ?: anchorPosition,
                modelAttitude = navAnchorAttitude,
                skyRotation = latest.skyRotation,
                radiusM = navSphereSettings.radiusM,
                anchorVisible = navSphereSettings.anchorVisible,
                // `hud hide` 默认同时收掉球面线条（那条指令的用途是"拍干净的场景图"），
                // 但录制 / 取证可以显式保留：`nav lines on` 覆盖这个总开关（BUG-0162）。
                // 标定物是房间里的实体，不受它影响。
                linesVisible = navSphereLinesVisible(hudPanelHidden, navLinesOverride),
                escapeAxisUniverseDirection = escapeAxis,
                escapeHalfAngleDegrees = halfAngleDegrees,
                escapeAligned =
                    escapeAxis != null &&
                        NavSphereGeometry.isAimedAtRing(
                            shipForward = latest.headingDirection(),
                            axis = escapeAxis,
                            halfAngleDegrees = halfAngleDegrees,
                        ),
                targetMarkers = targetMarkers,
                targetBadges = targetBadges,
                targetReadout = targetReadout,
                warpHint = warpHint,
                targetVisibleHalfAngleDegrees = targetVisibleHalfAngle,
                targetVisiblePreviewActive = navSphereSettings.targetVisiblePreviewActive,
            )
        // 房间侧与窗外侧写**同一个** state：两端各算一遍必然漂（姿态 / 半径 / 圈的轴）
        rig.render(renderState)
        if (navPortalMirrorEnabled) navSpherePortalLayer?.render(renderState)
        logNavSphereProbe(renderState, latest)
    }

    /**
     * 导航球"目标光点 vs 准星"坐标采样（1 Hz）。
     *
     * ## 为什么这条探针必须存在
     *
     * 用户 2026-11-25 报"几次跃迁一段时间后目标光点偏离准心"。只看画面分不清两种原因：
     * 船头真的偏了（球心夹角 > 0），还是球心相对眼睛移动造成的视差（球心夹角 ≈ 0、
     * 眼位夹角 > 0）。两种原因的修法完全不同，所以两个角都记，并显式给出视差。
     *
     * 坐标口径与探针位置见
     * [`docs/design/flight-trace.md`](../../../../../../docs/design/flight-trace.md)。
     *
     * @param state 本帧已经交给两个渲染端的同一份渲染态
     * @param flightState 本帧飞行状态（取 `A` 与船体三轴）
     */
    private fun logNavSphereProbe(
        state: NavSphereRenderState,
        flightState: FlightState,
    ) {
        // 通道关着时连采样都不做：这条是每帧路径，不能为一条没人看的日志付开方与反余弦。
        if (!FlightTrace.enabled) return
        val now = System.nanoTime()
        if (now - navProbeLogNanos < NAV_PROBE_LOG_INTERVAL_NANOS) return
        navProbeLogNanos = now
        val eye = currentViewerPose().eyeM
        val samples = navSphereProbeSamples(state, flightState.shipAttitude, eye)
        samples.forEach { sample ->
            // TRACE-PROBE(P10) 目标光点 / 准星球面坐标 + 眼位视差
            FlightTrace.event(TraceChannel.NAV, TraceCounters.NAV_SAMPLE) {
                navSphereProbeLine(sample)
            }
            if (sample.drifted) {
                // TRACE-PROBE(P11) 光点已经离开准星洞口：单独一行，便于 grep
                FlightTrace.event(TraceChannel.NAV, TraceCounters.NAV_DRIFT) {
                    String.format(
                        Locale.US,
                        "光点偏离准心 目标=%s 眼位夹角=%.2f°（阈值 %.2f°）球心夹角=%.2f° 视差=%+.2f° " +
                            "眼至球心=%.2fm 球半径=%.2fm",
                        sample.targetName,
                        sample.eyeSeparationDegrees,
                        NAV_PROBE_DRIFT_THRESHOLD_DEGREES,
                        sample.centerSeparationDegrees,
                        sample.parallaxDegrees,
                        sample.eyeOffsetFromCenterM,
                        sample.radiusM,
                    )
                }
            }
        }
    }

    /**
     * 导航球状态行（`nav status` / 抓握日志 / 建层日志共用）。
     *
     * 一行里要能回答：球多大、模型在不、模型朝哪、**船头在宇宙里朝哪**、窗心在房间哪里、
     * 圈在不在、是不是正抓着、以及**不变式 `R = Δ·A⁻¹` 的残差**。
     *
     * ## 三个读数为什么要分开写（ADR-0015 §4.5）
     *
     * 旧的「与飞船差」是误导：那个夹角就是天球旋转 `R` 的转角，不是"两者分离"的证据，
     * 而且当时 `Δ = A` 被当成公理，读数永远解释不了"为什么窗外看着偏 150°"。
     * 现在分别写出：
     *
     * | 读数 | 含义 |
     * | --- | --- |
     * | `模型Δ=` 方位/俯仰/滚转 | 模型在**房间**里的姿态（抓握标定写的量） |
     * | `船头(宇宙)=` 方位/俯仰 | 飞船在**天球**里的朝向（`A = R⁻¹Δ`，只读导出） |
     * | `模型偏离窗口=` | `Δ·(−Z)` 与房间正前方 `−Z` 的夹角；抓握转模型时它变、推杆时它不变 |
     * | `天球R 转角=` | 窗外整片天球相对房间转了多少（飞行唯一的写入量） |
     * | `不变式残差=` | `|R − Δ·A⁻¹|`，正常必须 `0.000000`；不为 0 说明有第三个写入者 |
     */
    private fun navStatusLine(): String {
        val modelEuler = NavSphereGeometry.shipEulerDegrees(navAnchorAttitude)
        val state = flight?.state?.value
        val shipEulerText =
            state?.let { NavSphereGeometry.shipEulerDegrees(it.shipAttitude) }
        val shipText =
            if (shipEulerText == null) {
                "无飞行会话"
            } else {
                "方位 ${"%.1f".format(shipEulerText.azimuthDegrees)}° " +
                    "俯仰 ${"%.1f".format(shipEulerText.pitchDegrees)}°"
            }
        // 模型偏离窗口：抓握/`nav anchor rot` 会改它，推杆 / `turn` 不会
        val modelOffWindowDegrees =
            NavSphereGeometry.angleBetweenDegrees(navAnchorAttitude.rotate(Vec3.FORWARD), Vec3.FORWARD)
        val skyText =
            if (state == null) {
                "无飞行会话"
            } else {
                "转角 ${"%.1f".format(skyRotationTurnDegrees(state.skyRotation))}°"
            }
        val residualText =
            if (state == null) {
                "无飞行会话"
            } else {
                "%.6f".format(invariantResidual(state))
            }
        val position = navAnchorPositionM
        val positionText =
            if (position == null) {
                "未摆位"
            } else {
                "(${"%.2f".format(position.x)}, ${"%.2f".format(position.y)}, ${"%.2f".format(position.z)})"
            }
        val ringText =
            when {
                lastEscapeAxisStageDirection == null -> "无（不在干扰范围）"
                flight == null -> "有（无飞行会话）"
                else -> "有（半角 ${"%.0f".format(SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2)}°）"
            }
        // 锚点模型是异步加载的 GLB：三种态要能分开读，否则"加载失败"与"被设置隐藏"在日志里
        // 长得一模一样（都是"看不见"，但一个要重新导出资产、一个只是开关）
        val anchorModelText =
            when {
                navSphereRig?.anchorModelReady() != true -> "加载中"
                navSphereSettings.anchorVisible -> "显示"
                else -> "隐藏"
            }
        return "半径=${navSphereSettings.radiusLabel()} " +
            "窗外侧=${navSpherePortalLayer?.worldCount() ?: 0} 扇窗 " +
            "锚点模型(GLB)=$anchorModelText " +
            "位置=$positionText " +
            "模型Δ=方位 ${"%.1f".format(modelEuler.azimuthDegrees)}° " +
            "俯仰 ${"%.1f".format(modelEuler.pitchDegrees)}° " +
            "滚转 ${"%.1f".format(modelEuler.rollDegrees)}° " +
            "船头(宇宙)=$shipText " +
            "模型偏离窗口=${"%.1f".format(modelOffWindowDegrees)}° " +
            "天球R $skyText " +
            "不变式残差=$residualText " +
            "逃逸圈=$ringText 抓握=${if (navAnchorDrag.grabbed) "抓住" else "松开"} " +
            "线条=${navLinesText()} " +
            navTargetStatusText()
    }

    /**
     * `nav status` 里的线条开关读数：显式开 / 关 / 跟随 HUD（见 [setNavLinesVisible]）。
     *
     * @return 形如 `开（强制）` 的短文本
     */
    private fun navLinesText(): String = navLinesModeText(navLinesOverride, hudPanelHidden)

    /**
     * 目标标记的读数（`nav status` 第一行的末尾）。
     *
     * 模拟器截图拿不到空间层（KB C20），所以"光点画在哪、箭头在第几档"在无真机期间
     * 只能靠读数：这里报**光点数 / 距离档 / 每支箭头的档位与方位**，
     * 与 `NavSphereRig` 用的是同一份 [lastNavTargetBadges]（不是另算一遍）。
     */
    private fun navTargetStatusText(): String {
        val visible = navSphereSettings.targetVisibleHalfAngleLabel()
        val preview = if (navSphereSettings.targetVisiblePreviewActive) "（预览中）" else ""
        if (lastNavTargetMarkers.isEmpty()) return "目标=无 可见范围=$visible$preview"
        val dots = lastNavTargetMarkers.joinToString("、") { marker ->
            "${marker.name}@${navTargetDotLevel(marker.distanceLightYears)}档"
        }
        val arrows =
            if (lastNavTargetBadges.isEmpty()) {
                "无（都在可见区内或没有目标）"
            } else {
                lastNavTargetBadges.joinToString("、") { badge ->
                    "${badge.name}[${badge.level}档 φ=${"%.0f".format(badge.azimuthDegrees)}° " +
                        "θ=${"%.1f".format(badge.offAngleDegrees)}° 权重=${"%.1f".format(badge.totalWeight)}]"
                }
            }
        return "目标光点=$dots 箭头=$arrows 可见范围=$visible$preview"
    }

    /**
     * 四元数代表的旋转角（度）：`2·acos(|w|)`，范围 `[0, 180]`。
     *
     * 用绝对值是因为 `q` 与 `−q` 是同一个姿态，不做这一步会出现"转了 360°"的假读数。
     */
    private fun skyRotationTurnDegrees(rotation: FlightQuat): Float {
        val radians = 2f * kotlin.math.acos(rotation.w.coerceIn(-1f, 1f))
        return (radians * 180.0 / Math.PI).toFloat()
    }

    /**
     * 不变式 I1 的残差：`max |R − Δ·A⁻¹|`（逐分量）。
     *
     * 这是"两份姿态没有脱钩"的唯一 O(1) 读数，写进 `nav status` 与每秒一行的
     * `FLIGHT-INPUT` 日志。正常恒为 0（同一个由 `R` 与 `Δ` 算出来的 `A`）；
     * 出现非零说明有人绕过了 [FlightState.withShipAttitude] / `withModelAttitude` 直接写字段。
     */
    private fun invariantResidual(state: FlightState): Float {
        val expected = state.modelAttitude * state.shipAttitude.conjugate()
        return maxOf(
            kotlin.math.abs(state.skyRotation.x - expected.x),
            kotlin.math.abs(state.skyRotation.y - expected.y),
            kotlin.math.abs(state.skyRotation.z - expected.z),
            kotlin.math.abs(state.skyRotation.w - expected.w),
        )
    }

    /**
     * 窗外侧镜像的 ECS 读数（`nav status` 的第二行）。
     *
     * 模拟器截图不含空间层（KB C20），所以"透过舷窗能不能看见"在无真机期间
     * 只能验到**实体被正确写入**这一层：有窗、局部位置随标定物变、缩放等于半径、可见性跟随。
     * 视觉结论由负责人实机确认。
     *
     * 2026-11-04 补：加上"准星↔窗心"的角距。A/B 截图要成立，准星必须真的落在窗口里，
     * 而这个角距是**唯一**能在没有画面的情况下判断"它是不是落进去了"的量。
     */
    private fun navPortalStatusLine(): String {
        val base = "NAV 窗外侧 · ${navSpherePortalLayer?.debugReadout() ?: "未建立"}"
        val center = scene?.viewportSnapshot()?.values?.firstOrNull()?.centerM ?: return base
        val anchor = navAnchorPositionM ?: return base
        val eye = eyePositionM
        val radius = navSphereSettings.radiusM
        // 准星在**房间里**的位置由 `Δ` 决定（`Δ·(−Z)`），不是天球船头 `A·(−Z)`：
        // 用 `A` 的话，只要天球与房间不同向（开局就差约 150°），这个角距就永远不接近 0，
        // 而它正是"准星是否落进窗心"的唯一无画面判据。
        val heading = flight?.state?.value?.headingInRoom() ?: Vec3.FORWARD
        val reticleWorld = anchor + heading * radius
        val windowM = Vec3(center.x.toFloat(), center.y.toFloat(), center.z.toFloat())
        val offAngle =
            NavSphereGeometry.angleBetweenDegrees(
                (reticleWorld - eye).normalized(),
                (windowM - eye).normalized(),
            )
        return base + " · 准星↔窗心=${"%.1f".format(offAngle)}° 眼到窗=${"%.2f".format(eye.distanceTo(windowM))} m"
    }

    /**
     * 每帧推进 HUD：摆位（每帧）+ 重画内容（4 Hz）+ 指向（每帧）+ 边缘箭头（每帧）。
     *
     * ## 为什么内容与姿态两个频率
     *
     * 每块面板重画都要 `TextureResource.create` 一张 640×288 的位图；60 Hz 重画四块
     * 就是每秒 240 次贴图注册（显存池会被打满，KB C30）。文字内容 4 Hz 已经比人眼读得动
     * 的速度快，姿态却必须每帧跟 —— 否则平移时面板会一格一格地跳。
     *
     * ## 顺序为什么是"摆位 → 重画 → 指向"
     *
     * 指向判定必须用**本帧已经写进实体**的姿态（`hudPanelPoses`），否则判的是"上一帧的
     * 面板位置"，玩家快速平移时会点空；重画只影响文字内容，与命中几何无关。
     *
     * @param session 飞行会话（读锁定目标 / 干扰 / 星体表）
     * @param state 当前飞行状态（读姿态，用于把目标方向换算到 Stage）
     * @param deltaSeconds 距上一帧的秒数（阻尼用）
     */
    private fun updateHud(session: FlightSession, state: FlightState, deltaSeconds: Float) {
        // 先把后台建好的贴图换绑（每帧都跑，不受展开 / 隐藏影响：收起态图标是
        // 收起时才上传的，只在 redrawHudIfDue 里 pump 会让它永远上不了屏）
        pumpHudUploads()
        val viewer = currentViewerPose()
        // 面板文案跟界面语言走（与平板同一条映射）；日志 / 调试回执仍固定中文。
        val hudTexts = readoutTextsOf(languageSettings.language)
        val planetRows = hudPlanetRowsCached(session, hudTexts)
        hudContents.putAll(
            hudDeckContents(
                HudSnapshot.of(telemetry, hudExtrasOf(session, planetRows, hudTexts), hudTexts),
                hudTexts,
            ),
        )
        applyHudPlacement(viewer, deltaSeconds)
        redrawHudIfDue()
        advanceHudPointer(session, viewer)
        publishNavigationState(session)
    }

    /**
     * 把当前姿态 / 可见性写到实体上。
     *
     * 三种状态：展开（四块面板 + 球）、收起（只剩四条门框竖线 + 中央那个 3° 图标）、
     * 整块隐藏（都不画）。姿态每帧都写，隐藏时也写 —— 展开的那一刻才写的话，
     * 面板会先出现在旧位置上再飞过来。
     *
     * ## 开合动画在这里落地
     *
     * [hudPortal] 给出本帧的**露出比例**：面板四边形按它变窄、靠外边缘贴住竖线，
     * 贴图窗口同步收窄（`hudPanelCrop`）—— 于是内容是"平移出画"，不是被压扁。
     * 竖线的亮度、伸出时的方形光效也都在这里写。
     *
     * ## 为什么四块各自阻尼而不是整组一起
     *
     * 整组一起阻尼时，玩家转头让四块同时"追"眼睛；各自的姿态是同一个锚点算出来的，
     * 一起阻尼与各自阻尼在数学上等价，但各自持有 `previous` 就不必为一个 `null` 首帧
     * 写特例 —— 哪块先建出来就先动。
     *
     * @param viewer 本帧观察者位姿
     * @param deltaSeconds 距上一帧的秒数（阻尼用）
     */
    private fun applyHudPlacement(viewer: HudViewerPose, deltaSeconds: Float) {
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        hudPortal.advance(nowSeconds)
        // 整块隐藏（`hud hide`）不走动画：玩家要的是"立刻看不到 HUD"，不是"看它收进去"
        val reveal = if (hudPanelHidden) 0f else hudPortal.revealFraction(nowSeconds)
        // 光效必须由 `hudPortal.glowSquares()` 给（它按阶段过滤），不能由 reveal 推：
        // 收起过程中 reveal 也在变，用 reveal 推就会以为"收起也有光效"
        val glowSquares =
            if (hudPanelHidden) {
                emptyList()
            } else {
                hudPortal.glowSquares(nowSeconds, widthM, heightM)
            }
        logHudPortalPhaseIfChanged(reveal, glowSquares.size)
        logHudGlowSquaresIfStarted(glowSquares)
        applyHudCropWindow(reveal, widthM)
        val panelsVisible = !hudPanelHidden && reveal > HUD_PORTAL_MIN_VISIBLE_REVEAL
        // 命中真值：本帧写进实体的那一份（姿态阻尼后 + 展开动画收窄后的宽度）。
        // 只在"确实画出来了"时才登记 —— 没有贴图的四边形玩家看不见，不该被点到。
        val visiblePanels = LinkedHashMap<HudPanelSlot, HudDeckVisiblePanel>(HudPanelSlot.entries.size)
        HudPanelSlot.entries.forEach { slot ->
            val panel = hudPanels[slot] ?: return@forEach
            val target =
                hudDeckSlotPose(
                    eyeM = viewer.eyeM,
                    slot = slot,
                    deckAzimuthDegrees = hudDeckAzimuthDegrees,
                    elevationOffsetDegrees = hudDeckElevationOffsetDegrees,
                )
            val pose =
                followHudPanelPose(
                    previous = hudPanelPoses[slot],
                    target = target,
                    deltaSeconds = deltaSeconds,
                )
            hudPanelPoses[slot] = pose
            val crop = hudPanelCrop(reveal, slot.side, widthM)
            panel.applyPose(pose, crop.widthM, heightM, offsetAlongRightM = crop.centerOffsetM)
            // 贴图还没绑上时**不显示**：UnlitMaterial 没有 baseColorTexture 时画出来是一块黑，
            // 展开瞬间会是四块挡住视野的黑板（实测展开 2 s 内整块视野发黑）。
            // 首帧贴图改为后台创建（KB C50）之后这个窗口期有 1–2 s，宁可晚一点出现也不画黑块。
            val drawn = panelsVisible && panel.textureSize != null
            panel.setVisible(drawn)
            if (drawn) {
                visiblePanels[slot] =
                    HudDeckVisiblePanel(
                        pose = pose,
                        widthM = crop.widthM,
                        heightM = heightM,
                        centerOffsetAlongRightM = crop.centerOffsetM,
                    )
            }
        }
        hudVisiblePanels = visiblePanels

        val hubSide = HudDeckSpec.hubDiameterMeters()
        // 球的位置（2026-11-04 用户拍板）：未抓取 = 整组中间偏下（定位核心）；
        // 抓取中 = 指针方向（跟手走，整组只取方位角）；松手后靠位姿阻尼自然滑回去
        val hubPlacement =
            hudHubPlacementDegrees(
                grabbed = hudHubGrab.grabbed,
                pointerAzimuthDegrees = hudPointerAzimuthDegreesLast,
                pointerElevationDegrees = hudPointerElevationDegreesLast,
                deckAzimuthDegrees = hudDeckAzimuthDegrees,
                elevationLimitDegrees = HUD_HUB_DRAG_ELEVATION_LIMIT_DEGREES,
            )
        val hubPose =
            followHudPanelPose(
                previous = hudHubPose,
                target =
                    hudDeckHubPose(
                        viewer.eyeM,
                        hubPlacement.azimuthDegrees,
                        hubPlacement.elevationDegrees,
                    ),
                deltaSeconds = deltaSeconds,
            )
        hudHubPose = hubPose
        hudHub?.let { hub ->
            hub.applyPose(hubPose, hubSide, hubSide)
            // 球与面板同显同隐，而且要等面板**完全伸出**才出现：滑到一半就浮出一个可拖的把手，
            // 玩家会以为"整组已经就位了"。收起后由图标接手，留着球会让人以为还能拖
            // 贴图未绑（=没有中央球内容）时同样不显示：无贴图的 UnlitMaterial 是一块黑
            hub.setVisible(
                !hudPanelHidden && hudPanelExpanded && reveal >= 1f && hub.textureSize != null,
            )
        }

        applyHudPortalDecor(nowSeconds, widthM, heightM, glowSquares)

        val iconWanted = !hudPanelHidden && !hudPanelExpanded && reveal <= HUD_PORTAL_MIN_VISIBLE_REVEAL
        if (!iconWanted) {
            hudIcon?.setVisible(false)
            return
        }
        val content = content ?: return
        val icon = ensureHudIcon(content) ?: return
        if (!hudIconUploaded && (scene?.pendingBuildCount() ?: 0) == 0) {
            // 图标内容恒定：上传一次就够，收起 / 展开不必重画。
            // 异步：贴图创建 700–900 ms（KB C50），收起动作本身不该卡这么久。
            // 等建窗队列空再传：后台创建贴图会抢 CPU，冷启动时让建窗先跑完。
            hudIconUploaded = icon.uploadAsync({ hudIconRasterizer.renderCollapsedIcon() }, hudTextureExecutor)
        }
        val side = HudPanelSpec.collapsedIconMeters()
        icon.applyPose(hubPose, side, side)
        // 同面板：贴图未绑时不显示（否则是一个黑方块，正好在视野中央）
        icon.setVisible(icon.textureSize != null)
    }

    /**
     * 方形光效从"没有"变成"有"时打一条日志。
     *
     * 光效只在伸出的 0.26 s 里存在（且每块自己的寿命只有 0.55 个露出进程），
     * `hud status` 单次调用 0.8–1.4 s 抓不到、空间层截图也拿不到（KB C20）。
     * 只有主动打一条，"光效真的被建出来并挂到场景里"这件事才有设备侧证据。
     *
     * @param squares 本帧的方形光效列表（空 = 这一帧不画）
     */
    private fun logHudGlowSquaresIfStarted(squares: List<HudPortalGlowSquare>) {
        val started = squares.isNotEmpty() && !hudPortalGlowWasVisible
        hudPortalGlowWasVisible = squares.isNotEmpty()
        if (!started) return
        val first = squares.first()
        Log.i(
            TAG_EDITOR_HOST,
            "HUD 光效: 伸出中 %d 块/面板（沿 %d 条竖线，首块 %.2f cm，距竖线 %.2f cm）"
                .format(
                    squares.size,
                    HudPanelSlot.entries.size,
                    first.sizeM * 100f,
                    first.travelM * 100f,
                ),
        )
    }

    /**
     * 开合阶段变化时打一条日志（模拟器上"动画播完了没有"的唯一证据）。
     *
     * 模拟器截图拿不到空间层（KB C20），而 `hud status` 单次调用有 0.8–1.4 s 开销，
     * 比 0.22 s 的收起窗口长得多 —— 只有阶段切换那一刻主动打一条，才判得出"真的走完了"。
     *
     * @param reveal 本帧的面板露出比例（0..1）
     * @param glowSquareCount 本帧每块面板的方形光效块数（0 = 不画光效）
     */
    private fun logHudPortalPhaseIfChanged(reveal: Float, glowSquareCount: Int) {
        val phase = hudPortal.phase
        if (phase == hudPortalLastPhase) return
        Log.i(
            TAG_EDITOR_HOST,
            "HUD 开合: ${hudPortalLastPhase.name} → ${phase.name}（露出 %.2f · 光效 %d 块/面板）"
                .format(reveal, glowSquareCount),
        )
        hudPortalLastPhase = phase
    }

    /**
     * 把"露出比例"写成两张网格的 UV 窗口（左 / 右各一次，同值不重建）。
     *
     * 同侧两块面板共用一段窗口，所以一帧最多两次 `replaceWithMeshModel`（4 个顶点）。
     * 展开态 / 收起态窗口不变，因此**稳态下这两行不产生任何 GPU 操作**。
     *
     * @param reveal 面板露出比例（0..1）
     * @param widthM 面板完整宽度（米）
     */
    private fun applyHudCropWindow(reveal: Float, widthM: Float) {
        val meshes = hudCropMesh ?: return
        HudDeckSide.entries.forEach { side ->
            val crop = hudPanelCrop(reveal, side, widthM)
            meshes.applyWindow(side, crop.u0, crop.u1)
        }
    }

    /**
     * 摆四条门框竖线与伸出时的方形光效。
     *
     * 竖线**两种状态都可见**：展开时是亮黄的门框，收起后变灰（`hudEdgeLineRgb` 把色相也去掉，
     * 只压亮度会看起来"还在发光只是暗了"）。光效只在伸出时存在，收起时直接隐藏 ——
     * "面板收进异空间，光效也在异空间"是用户给的观感设定，不需要淡出。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param widthM 面板完整宽度（米）
     * @param heightM 面板完整高度（米）
     * @param squares 本帧每块面板的方形光效（已按阶段过滤；收起时为空）
     */
    private fun applyHudPortalDecor(
        nowSeconds: Double,
        widthM: Float,
        heightM: Float,
        squares: List<HudPortalGlowSquare>,
    ) {
        val lineRgb = hudEdgeLineRgb(hudPortal.lineBrightness(nowSeconds))
        val lineWidthM = edgeLineWidthMeters()
        val lineHeightM = edgeLineHeightMeters()
        HudPanelSlot.entries.forEach { slot ->
            val pose = hudPanelPoses[slot]
            val line = hudEdgeLines[slot]
            val glowQuads = hudPortalGlows[slot]
            if (pose == null) {
                line?.setVisible(false)
                glowQuads?.forEach { it.setVisible(false) }
                return@forEach
            }
            val linePose = hudDeckEdgeLinePose(pose, slot.side, widthM)
            line?.applyPose(linePose, lineWidthM, lineHeightM)
            line?.setColor(lineRgb)
            line?.setVisible(!hudPanelHidden)
            if (glowQuads == null) return@forEach
            // 光效从竖线往面板内侧走：左槽位往右、右槽位往左，与面板伸出的方向一致
            val inwardSign = -slot.side.azimuthSign
            val rightAxis = pose.rightAxis()
            glowQuads.forEachIndexed { index, quad ->
                val square = squares.getOrNull(index)
                if (square == null) {
                    quad.setVisible(false)
                    return@forEachIndexed
                }
                val center =
                    linePose.centerM +
                        rightAxis * (inwardSign * square.travelM) +
                        pose.upAxis * square.alongLineM
                quad.applyPose(
                    pose = HudPanelPose(centerM = center, toEye = pose.toEye, upAxis = pose.upAxis),
                    widthM = square.sizeM,
                    heightM = square.sizeM,
                )
                quad.setColor(hudPortalGlowRgb(square.brightness))
                quad.setVisible(!hudPanelHidden)
            }
        }
    }


    /**
     * 按节流间隔重画四块面板内容（内容没变的那块不上传）。
     *
     * 贴图注册是这条链路上唯一真正贵的操作。上传失败时 `upload` 保留上一帧贴图，
     * 那块面板停在旧读数而不是变白 —— 四块各自独立，一块失败不影响其余三块。
     */
    private fun redrawHudIfDue() {
        if (hudPanelHidden) return
        val now = System.nanoTime()
        if (lastHudDrawNanos != 0L && now - lastHudDrawNanos < HUD_PANEL_REDRAW_INTERVAL_NANOS) return
        // **收起态也预烘焙一次**：冷启动默认是收起态，玩家通常几秒后才展开。趁这段时间
        // 把四块面板 + 导航球的贴图在后台建好，展开那一刻就有内容。
        // 只烘焙一轮：收起态若长期持续提交（内容每帧都在变），后台会一直占着一张
        // 640×288 的创建任务与渲染池，白耗电量。
        //
        // 但必须**等建窗队列清空**再开始：贴图创建在后台线程吃 CPU，与主线程建窗同帧
        // 并行会把单扇窗从 0.7 s 拖到 3 s（模拟器核数少，实测首帧 3058 ms）。
        // 窗先出画面，HUD 贴图晚几秒没有观感损失。
        if (!hudPanelExpanded && hudPrebakedWhileCollapsed) return
        if (!hudPanelExpanded && (scene?.pendingBuildCount() ?: 0) > 0) return
        lastHudDrawNanos = now
        // 只**提交**后台任务，不在这里光栅化 / 建贴图：
        // 七张 640×576 贴图同步创建在模拟器上是 5 s（KB C50），首帧同步做就是 ANR（BUG-0049）。
        // 提交立刻返回；建好之后由 `pumpHudUploads`（每帧开头）换绑，晚一两帧无所谓。
        if (!hudHubUploaded) {
            hudHub?.let { hub ->
                hudHubUploaded = hub.uploadAsync({ hudDeckRasterizer.renderHubBall() }, hudTextureExecutor)
            }
        }
        HudPanelSlot.entries.forEach { slot ->
            val panel = hudPanels[slot] ?: return@forEach
            val content = hudContents[slot] ?: return@forEach
            if (content == hudUploadedContents[slot]) return@forEach
            if (panel.uploadAsync({ hudDeckRasterizer.render(content) }, hudTextureExecutor)) {
                hudUploadedContents[slot] = content
            }
        }
    }

    /**
     * 把后台建好的 HUD 贴图换绑到材质上（主线程，每帧一次，代价只有几次原子读）。
     *
     * `FAILED` 时必须把「这张内容已上传」的标记清掉，否则这块面板会永远停在失败那一刻；
     * 同步路径（[HudPanelEntity.upload]）失败时不更新标记，语义与此一致。
     */
    private fun pumpHudUploads() {
        hudHub?.let { hub ->
            if (hub.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) hudHubUploaded = false
        }
        HudPanelSlot.entries.forEach { slot ->
            val panel = hudPanels[slot] ?: return@forEach
            if (panel.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) hudUploadedContents.remove(slot)
        }
        hudIcon?.let { icon ->
            if (icon.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) hudIconUploaded = false
        }
        hudCursor?.let { cursor ->
            if (cursor.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) hudCursorUploaded = false
        }
        // 收起态的预烘焙算完成：四块面板都已有贴图（`redrawHudIfDue` 见标记就停止提交）
        if (!hudPrebakedWhileCollapsed && !hudPanelExpanded && hudHubUploaded) {
            val allPanelsReady =
                HudPanelSlot.entries.all { hudPanels[it]?.textureSize != null }
            if (allPanelsReady) hudPrebakedWhileCollapsed = true
        }
    }

    /**
     * 推进"指向链路"：**注视与手柄射线走同一条路**，谁有数据用谁。
     *
     * | 状态 | 判定 |
     * | --- | --- |
     * | 收起 | 指向中央 3° 图标 **或某块面板的空位**（停 0.4 s 或扣扳机）→ 展开；光标贴在图标 / 门框竖线上 |
     * | 展开 | 指向 → 命中球 / 面板行 → 拖球转整组、行星行停 0.6 s 锁定、四块都不看 3 s 收起 |
     *
     * 手柄射线优先于注视：真机上玩家抬起手柄就是要用手柄，注视只是"没手柄时"的降级。
     * 模拟器会给右手柄一个**静态占位位姿**（KB C37），所以这条分支在模拟器上也会走，
     * 只是射线方向永远是同一个方位（≈ +38° / −12°）—— 验证注视链路要用 `hud pointer gaze`。
     *
     * @param session 飞行会话（锁定目标用）
     * @param viewer 本帧观察者位姿
     */
    private fun advanceHudPointer(session: FlightSession, viewer: HudViewerPose) {
        if (hudPanelHidden) {
            resetHudGaze()
            return
        }
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        val controllerRay = controllerRayOf()
        hudPointerFromController = controllerRay != null
        val pointer = controllerRay ?: HudPointer(originM = viewer.eyeM, direction = viewer.forward)

        if (!hudPanelExpanded) {
            advanceCollapsedHudPointer(nowSeconds, viewer, controllerRay, pointer)
            return
        }
        hudIconDwell.reset()

        val hit =
            if (hudPointerSource == HudPointerSource.CONTROLLER && controllerRay == null) {
                null
            } else {
                // 命中必须用**本帧画出来的几何**（`hudVisiblePanels`）：按目标姿态现算会让命中框
                // 领先画面 —— 摆位有 0.2 s 阻尼、展开动画又把面板收窄，玩家会点到还没画出来的行。
                hudDeckPickVisible(
                    pointer = pointer,
                    hubPose = hudHubPose ?: hudDeckHubPose(viewer.eyeM, hudDeckAzimuthDegrees),
                    panels = hudVisiblePanels,
                )
            }
        hudGazeHit = hit
        hudGazePoint = (hit as? HudDeckHit.Panel)?.point
        hudPointerAzimuthDegreesLast = hudPointerAzimuthDegrees(pointer)
        hudPointerElevationDegreesLast = hudPointerElevationDegrees(pointer)

        // 扳机每帧**无条件**取走（读后清）：
        // 抓球期间它表示"把手放下"，其余时候才表示"锁行星"（BUG-0022）
        val triggerClicked = hudControllerRay.consumeTriggerClick()
        val releasedByTrigger = triggerClicked && hudHubGrab.grabbed
        // 只有这个输入源真的派发过握持事件，才把"没按住"当成放手信号（模拟器从不派发）。
        // 标定物抓着时握持键归导航球：同一颗键不能同时拖两颗球（抓握互斥）
        val gripHeld =
            hudControllerRay.gripSignalSeen() && hudControllerRay.gripHeld() && !navAnchorDrag.grabbed
        val wasGrabbed = hudHubGrab.grabbed
        val wasHeldByGrip = hudHubGrab.heldByGrip

        val rotated =
            hudHubGrab.update(
                hit = hit,
                pointerAzimuthDegrees = hudPointerAzimuthDegreesLast,
                currentDeckAzimuthDegrees = hudDeckAzimuthDegrees,
                nowSeconds = nowSeconds,
                gripHeld = gripHeld,
                releaseRequested = releasedByTrigger,
            )
        // 抓取会话的两条边沿各打一条：抓取是"整组方位"唯一的产品写入口，
        // 出问题时（面板跑到身后）必须能从日志看出"谁在什么时候抓的、怎么放的"
        if (!wasGrabbed && hudHubGrab.grabbed) {
            Log.i(
                TAG_EDITOR_HOST,
                "HUD 抓住（${if (gripHeld) "按住握持" else "指向球 0.3 s"}）· ${hudStatusLine()}",
            )
        }
        if (wasGrabbed && !hudHubGrab.grabbed) {
            // 抓球期间自动收起被跳过 ⇒ 松手那一帧所有槽位都已过期，会"松手就收起"。
            // 松手时重新起算，玩家才有正常的 3 s 回滞（BUG-0023）
            markDeckSeen()
            val reason =
                when {
                    releasedByTrigger -> "扣扳机"
                    wasHeldByGrip && !gripHeld -> "松开握持"
                    else -> "指着面板"
                }
            Log.i(TAG_EDITOR_HOST, "HUD 松手（$reason）· ${hudStatusLine()}")
        }
        if (rotated != null) {
            // 1° 以内的抖动不写：否则整组一直追一个几乎不变的目标，看起来像在微颤
            if (abs(wrapDegrees(rotated - hudDeckAzimuthDegrees)) >= HUD_AZIMUTH_DEAD_ZONE_DEGREES) {
                hudDeckAzimuthDegrees = rotated
            }
        }

        // 抓住球期间不计自动收起：玩家正在调整整组，界面不该自己消失
        if (!hudHubGrab.grabbed) {
            val lookedAt = (hit as? HudDeckHit.Panel)?.slot
            if (lookedAt != null) hudExpiredSlots.remove(lookedAt)
            // 指着中央球 = 正在操作整组的把手，不算"离开面板"。
            // 不这么写会死循环：盯着球 3 s → 收起 → 图标就长在球的位置 → 0.4 s 又展开，
            // 面板每隔 3.4 s 闪一次（2026-11-04 模拟器实测）。
            if (hit == HudDeckHit.Hub) {
                markDeckSeen()
            } else {
                val expired = hudAutoCollapse.update(lookedAt, nowSeconds)
                if (expired.isNotEmpty()) {
                    hudExpiredSlots.addAll(expired)
                    if (hudExpiredSlots.size >= HudPanelSlot.entries.size) {
                        setHudExpanded(false, "视线离开 ${"%.0f".format(HUD_AUTOCOLLAPSE_SECONDS)} s")
                        return
                    }
                }
            }
            val lockTargetId =
                (hit as? HudDeckHit.Panel)?.let { panelHit ->
                    hudContents[panelHit.slot]?.let { content -> hudDeckLockTargetAt(content, panelHit.point) }
                }
            // 手柄扣扳机 = "不用等停留，现在就锁"；本帧刚用它松手时不再当成点击（BUG-0022）
            if (triggerClicked && !releasedByTrigger) {
                val click = hudDeckClickAction(expanded = true, hit = hit, lockTargetId = lockTargetId)
                if (click is HudDeckClick.LockTarget) {
                    lockHudPlanet(session, click.targetId)
                }
            }
            hudRowDwell.update(lockTargetId, nowSeconds)?.let { targetId -> lockHudPlanet(session, targetId) }
        }
        applyHudCursor(viewer, pointer, fromController = controllerRay != null)
    }

    /**
     * 收起态的指向：只认中央图标 / 面板空位，看不见面板行。
     *
     * ## 为什么注视与手柄取**并集**（不是谁优先）
     *
     * 收起态只有**一个**可点目标，误触的代价是"面板展开、什么也没改"。
     * 取并集意味着"看着它"和"指着它"都算数 —— 真实设备上两种习惯的玩家都不会卡住。
     * 展开态才是"手柄优先"：那时候面板会挡住视野，手柄是明确的主动意图。
     *
     * ## 为什么扳机**必须指向才展开**（2026-11-13 改，见 changes 同名报告）
     *
     * 旧行为是"收起态扣扳机就展开，不问指向"。当时的理由是"手柄位姿不准时（模拟器恒为
     * 静态占位，KB C37）别让面板打不开"（BUG-0021）。但它把扳机声明成了 HUD 独占的全局热键：
     * 将来任何"扳机 = 确认 / 采集 / 交互"的功能都会顺带弹出面板。现在改为：
     *
     * | 收起态 + 扣扳机 | 行为 |
     * | --- | --- |
     * | 指着图标 / 面板空位（`hit != null`） | 展开（与旧行为一致） |
     * | 指着别处（`hit == null`） | **不展开**，这次点击也不由 HUD 认领（留给别的功能） |
     *
     * "面板打不开"的死路不再是问题：注视与手柄取并集，两种指法任一命中即可；展开还有
     * 0.4 s 停留这条不依赖扳机的路径。
     *
     * @param nowSeconds 单调时钟（秒）
     * @param viewer 本帧观察者位姿（注视来源）
     * @param controllerRay 本帧手柄射线；`null` = 拿不到（降级到注视）
     * @param pointer 本帧实际使用的指向（手柄优先）
     */
    private fun advanceCollapsedHudPointer(
        nowSeconds: Double,
        viewer: HudViewerPose,
        controllerRay: HudPointer?,
        pointer: HudPointer,
    ) {
        hudRowDwell.reset()
        hudHubGrab.reset()
        hudAutoCollapse.reset()
        hudExpiredSlots.clear()
        hudGazePoint = null
        // 图标贴在球的（阻尼后）位置：用目标姿态会在"刚收起的那几帧"把光标画到旧位置
        val iconPose = hudHubPose ?: hudDeckHubPose(viewer.eyeM, hudDeckAzimuthDegrees)
        val hit = collapsedDeckHit(iconPose, viewer, pointer)
        hudGazeHit = hit
        if (hudIconDwell.update(hit != null, nowSeconds)) {
            setHudExpanded(true, if (hit is HudDeckHit.CollapsedPanel) "视线移向面板区域" else "指向图标")
            return
        }
        // 只在真的指着 HUD 时才认领扳机：没指着时这次点击留给别的功能（过期会被丢弃，
        // 见 ControllerRaySource.consumeTriggerClick），HUD 不做"任意位置弹菜单"的全局热键
        if (hit != null && hudControllerRay.consumeTriggerClick()) {
            setHudExpanded(
                true,
                if (hit is HudDeckHit.CollapsedPanel) "手柄点击面板区域" else "手柄点击图标",
            )
            return
        }
        applyHudCursor(viewer, pointer, fromController = controllerRay != null)
    }

    /**
     * 收起态"这条指向打到了什么"：中央图标，或某块面板**本该在**的那块空处。
     *
     * ## 为什么收起态现在有两个入口
     *
     * 收起后面板整块没入外侧竖线（见 [HudDeckPortal]），那块空处就是"面板的位置"。
     * 用户 2026-11-04 要求"视线移向虚拟面板区域时，竖线先亮起、面板再滑出来"，
     * 所以"看着原来那块面板的地方"必须能展开 —— 但它不能是图标那条判定的副本，
     * 于是用 [HudDeckHit.CollapsedPanel] 这个独立的命中值表达（`Icon` 仍是中央图标）。
     *
     * `hud pointer` 调试开关照旧生效：
     * - `AUTO`：手柄射线与注视**取并集**，任一命中都算；
     * - `GAZE`：只认注视（模拟器验注视链路用）；
     * - `CONTROLLER`：只认手柄（模拟真机、验"仅手柄也能开面板"）。
     *
     * @param iconPose 图标当前姿态
     * @param viewer 观察者位姿
     * @param pointer 手柄优先的指向（没有手柄数据时它就是注视）
     * @return [HudDeckHit.Icon] / [HudDeckHit.CollapsedPanel] / `null`
     */
    private fun collapsedDeckHit(
        iconPose: HudPanelPose,
        viewer: HudViewerPose,
        pointer: HudPointer,
    ): HudDeckHit? {
        val gazePointer = HudPointer(originM = viewer.eyeM, direction = viewer.forward)
        // AUTO 下降级时 `pointer` 本来就等于注视，所以这一条同时覆盖"没有手柄"的传统路径
        val byPointer = collapsedHitOf(pointer, iconPose, viewer)
        if (hudPointerSource == HudPointerSource.CONTROLLER) return byPointer
        if (hudPointerSource == HudPointerSource.GAZE) {
            return collapsedHitOf(gazePointer, iconPose, viewer)
        }
        if (byPointer != null) return byPointer
        return collapsedHitOf(gazePointer, iconPose, viewer)
    }

    /**
     * 一条指向在收起态下的命中：先判中央图标（3° 容差），再判四块面板的空位。
     *
     * 顺序有讲究：图标贴在球的位置，与四个槽位几何上不重叠，但**先判图标**能保证
     * "看着菜单按钮"永远是同一个语义，不会被将来调大面板容差吞掉。
     *
     * @param pointer 指向
     * @param iconPose 图标姿态
     * @param viewer 观察者位姿（面板空位的摆放锚点就是眼睛）
     */
    private fun collapsedHitOf(
        pointer: HudPointer,
        iconPose: HudPanelPose,
        viewer: HudViewerPose,
    ): HudDeckHit? {
        if (hudCollapsedIconHit(iconPose, pointer)) return HudDeckHit.Icon
        val deckHit =
            hudDeckPick(
                pointer = pointer,
                deckAzimuthDegrees = hudDeckAzimuthDegrees,
                anchorM = viewer.eyeM,
                elevationOffsetDegrees = hudDeckElevationOffsetDegrees,
            )
        val panelHit = deckHit as? HudDeckHit.Panel ?: return null
        return HudDeckHit.CollapsedPanel(panelHit.slot)
    }

    /**
     * 本帧的手柄射线（受 `hud pointer` 调试开关控制）。
     *
     * 顺序：强制注视 → 调试注入 → 真实手柄。注入的射线从**眼睛**出发（只验命中链路，
     * 不模拟"手在胸前"的视差），所以它的光标会落在真正的命中点上。
     *
     * @return 射线；`null` = 强制注视、或平台没给位姿
     */
    private fun controllerRayOf(): HudPointer? {
        if (hudPointerSource == HudPointerSource.GAZE) return null
        val debugAzimuth = hudDebugRayAzimuthDegrees
        if (debugAzimuth != null) {
            val azimuth = Math.toRadians(debugAzimuth.toDouble())
            val elevation = Math.toRadians(hudDebugRayElevationDegrees.toDouble())
            val horizontal =
                (Vec3.FORWARD * cos(azimuth).toFloat() + Vec3.RIGHT * sin(azimuth).toFloat()).normalized()
            val direction =
                (horizontal * cos(elevation).toFloat() + Vec3.UP * sin(elevation).toFloat()).normalized()
            return HudPointer(originM = currentViewerPose().eyeM, direction = direction)
        }
        return hudControllerRay.currentRay()
    }

    /**
     * 把指向光标摆到本帧的落点上（只有手柄射线才画）。
     *
     * 为什么只有手柄画：注视光标会跟着头一直抖，看起来像准星乱飞；而且头朝向本身
     * 就是"看向哪"的反馈，不需要额外标记。手柄是**离身**的指向，没有光标就无从判断。
     *
     * @param viewer 本帧观察者位姿（取眼睛位置）
     * @param pointer 本帧指向
     * @param fromController 本帧指向是否来自手柄
     */
    private fun applyHudCursor(viewer: HudViewerPose, pointer: HudPointer, fromController: Boolean) {
        if (!fromController || hudPanelHidden) {
            hudCursorDistanceM = null
            hudCursorOnTarget = false
            hudCursor?.setVisible(false)
            return
        }
        val sceneContent = content ?: return
        val cursor = ensureHudCursor(sceneContent) ?: return
        if (!hudCursorUploaded && (scene?.pendingBuildCount() ?: 0) == 0) {
            // 同图标：冷启动先让建窗跑完（后台贴图创建会抢 CPU）
            hudCursorUploaded = cursor.uploadAsync({ hudDeckRasterizer.renderPointerDot() }, hudTextureExecutor)
        }
        val placement = hudCursorPlacement(pointer, viewer.eyeM, hudCursorAnchorM())
        if (placement == null) {
            hudCursorDistanceM = null
            hudCursorOnTarget = false
            cursor.setVisible(false)
            return
        }
        cursor.applyPose(placement.pose, placement.sizeM, placement.sizeM)
        // 贴图未绑时不显示：没有 baseColorTexture 的 UnlitMaterial 画出来是黑点
        cursor.setVisible(cursor.textureSize != null)
        hudCursorDistanceM = (placement.pose.centerM - viewer.eyeM).length()
        hudCursorOnTarget = placement.onTarget
    }

    /**
     * 光标该贴在哪个世界点上。
     *
     * @return 命中点；没命中 / 拿不到对应姿态时 `null`（光标改走"固定深度"的兜底位置）
     */
    private fun hudCursorAnchorM(): Vec3? =
        when (val hit = hudGazeHit) {
            null -> null
            HudDeckHit.Icon, HudDeckHit.Hub -> hudHubPose?.centerM
            is HudDeckHit.CollapsedPanel -> {
                // 收起态指着"面板原来在的地方"：光标贴在**门框竖线**上，
                // 告诉玩家"你指的就是这条线"（它马上会亮起来把面板吐出来）
                hudPanelPoses[hit.slot]?.let { pose ->
                    hudDeckEdgeLinePose(pose, hit.slot.side, HudDeckSpec.panelWidthMeters()).centerM
                }
            }
            is HudDeckHit.Panel -> {
                val pose = hudPanelPoses[hit.slot]
                if (pose == null) {
                    null
                } else {
                    hudPanelPointM(
                        pose = pose,
                        point = hit.point,
                        widthM = HudDeckSpec.panelWidthMeters(),
                        heightM = HudDeckSpec.panelHeightMeters(),
                    )
                }
            }
        }

    /**
     * 取指向光标实体（必要时补建；幂等）。
     *
     * 与图标一样按需创建：大多数玩家用注视，没手柄的会话不该白挂一份渲染资源。
     * 尺寸先按兜底深度给，真正的尺寸每帧由 `hudCursorPlacement` 写入。
     *
     * @param sceneContent 场景内容容器
     * @return 光标句柄；网格 / 材质建不出来时 `null`（没有光标，业务判定不受影响）
     */
    private fun ensureHudCursor(sceneContent: SpatialViewContent): HudPanelEntity? {
        hudCursor?.let { return it }
        val side = HudDeckSpec.cursorSizeMeters(HudDeckSpec.CURSOR_MISS_DISTANCE_M)
        val created = HudPanelEntity.create(sceneContent, HUD_CURSOR_ENTITY_NAME, side, side) ?: return null
        created.setVisible(false)
        hudCursor = created
        return created
    }

    /**
     * 指向锁定一颗行星（与平板导航页走**同一条**入口，所以相位守卫只有一份）。
     *
     * @param session 飞行会话
     * @param targetId 目标 id（来自面板行；找不到就什么都不做 —— 换系统时行会先于表更新一帧）
     */
    private fun lockHudPlanet(session: FlightSession, targetId: String) {
        val target = session.systemBodyList().firstOrNull { it.id == targetId } ?: return
        Log.i(TAG_EDITOR_HOST, "HUD: 指向锁定 → ${lockNavigationTarget(target)}")
    }

    /** 清空指向链路的状态（隐藏 / 收起 / 换场景时调；不调的话旧计时会跨状态生效）。 */
    private fun resetHudGaze() {
        hudGazeHit = null
        hudGazePoint = null
        hudRowDwell.reset()
        hudIconDwell.reset()
        hudHubGrab.reset()
        hudAutoCollapse.reset()
        hudExpiredSlots.clear()
        // 光标也是"指向"的一部分：整块隐藏后它不该继续飘在房间里
        hudCursorDistanceM = null
        hudCursorOnTarget = false
        hudCursor?.setVisible(false)
    }

    /**
     * 把"本系星体表 / 锁定目标 / 所在系统"发布成 Compose 状态（导航页订阅）。
     *
     * 每帧写同值不会触发重组（`mutableStateOf` 用结构相等判定），
     * 所以这里不必自己节流；真正变化的只有抵达新系统与锁定 / 解锁的那一刻。
     */
    private fun publishNavigationState(session: FlightSession) {
        val bodies = session.systemBodyList()
        if (bodies !== navigationBodies) navigationBodies = bodies
        // 导航页的"已锁定"要报最初锁定的天文结构：航点下潜会把飞行目标换成子结构，
        // 照飞行目标写会让页面在途中把"星系团 A"改成"星系 B"（2026-11-15）
        val locked = session.navigationTarget() ?: session.warpTarget()
        if (locked != navigationLockedTarget) navigationLockedTarget = locked
        // 停靠结构：抵达后锁定已清空，导航页那一格靠它才不会写"未锁定目标"
        val docked = dockedStructureTargetOf(session)
        if (docked != navigationDockedTarget) navigationDockedTarget = docked
        val label =
            arrivedSystem?.let { readoutTextsOf(languageSettings.language).hudSystemCenterLabel(it) }
        if (label != navigationSystemLabel) navigationSystemLabel = label
    }

    /**
     * 整块显示 / 隐藏面板（`hud show|hide`）。
     *
     * `show` **一律回到展开态**：玩家敲 `hud show` 的意图是"我要读面板"，
     * 而不是"我要一个图标"。收起态由 [setHudExpanded] 负责。
     *
     * @param visible `true` = 展开并显示
     */
    private fun setHudPanelVisible(visible: Boolean): String {
        hudPanelHidden = !visible
        if (visible) {
            hudPanelExpanded = true
            // `show` 不走开合动画：指令的语义是"立刻给我看读数"，不是"播一段伸出"
            hudPortal.snapShown(System.nanoTime() * NANOS_TO_SECONDS)
            markDeckSeen()
        } else {
            hudPortal.snapHidden(System.nanoTime() * NANOS_TO_SECONDS)
        }
        applyHudPlacement(currentViewerPose(), deltaSeconds = 0f)
        resetHudGaze()
        if (hudPanelExpanded) markDeckSeen()
        val result = "${if (visible) "展开" else "隐藏"} HUD 面板 · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 展开 / 收起（收起后只剩四条门框竖线 + 中央 3° 图标）。
     *
     * ## 目标状态与动画是两件事
     *
     * `hudPanelExpanded` 立刻翻转（命中判定、光标锚点、图标可见性都按它走），
     * **画面**由 [hudPortal] 用 0.22 s / 0.26 s 滑进去 / 滑出来。两者分开的好处：
     * 收起动画播到一半时点击语义已经是"收起态"，不会出现"面板正在消失却还能锁定行星"。
     *
     * 展开时把四个槽位都标成"刚看过"：不标的话，自动收起计时会立刻按"从来没看过"
     * 判四块全超时，展开下一帧又收回去（自杀式振荡）。
     *
     * @param expanded `true` = 展开
     * @param reason 触发原因（写进日志；`null` = 由指令触发）
     */
    private fun setHudExpanded(expanded: Boolean, reason: String? = null): String {
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        // 没有"露出窗口"网格时退回无动画（否则面板会被整块压扁，比不播动画更难看）
        val animate = hudCropMesh != null
        hudPanelExpanded = expanded
        if (expanded) hudPanelHidden = false
        if (!animate) {
            if (expanded) hudPortal.snapShown(nowSeconds) else hudPortal.snapHidden(nowSeconds)
        } else {
            if (expanded) hudPortal.expand(nowSeconds) else hudPortal.collapse(nowSeconds)
        }
        applyHudPlacement(currentViewerPose(), deltaSeconds = 0f)
        resetHudGaze()
        if (expanded) markDeckSeen()
        val suffix = reason?.let { "（$it）" } ?: ""
        val result = "HUD 面板${if (expanded) "展开" else "收起（没入竖线）"}$suffix · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /** 把四个槽位都标成"刚被看过"（展开 / 首次创建时调一次，避免自动收起立刻触发）。 */
    private fun markDeckSeen() {
        hudAutoCollapse.begin(System.nanoTime() * NANOS_TO_SECONDS)
        hudExpiredSlots.clear()
    }

    /** 三态轮换：展开 → 收起为图标 → 整块隐藏 → 展开。 */
    private fun toggleHudPanel(): String =
        when {
            hudPanelHidden -> setHudPanelVisible(true)
            hudPanelExpanded -> setHudExpanded(false)
            else -> setHudExpanded(true)
        }

    /**
     * 直接设整组旋转角（`hud azimuth <度>`；握球拖动写的是同一个状态）。
     *
     * @param degrees 整组旋转角（度，相对用户拍板的默认摆位）；超界钳到 ±180°
     */
    private fun setHudAzimuth(degrees: Float): String {
        hudDeckAzimuthDegrees = wrapDegrees(degrees)
        hudHubGrab.reset()
        val result = "HUD 整组方位=${"%.0f".format(hudDeckAzimuthDegrees)}° · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 松开正在拖动的中央球（`hud release`）。
     *
     * 产品手势是扳机 / 松开握持（见 [com.spacetraveler.hud.HudDeckHubGrab]），
     * 这条指令只是让模拟器验收不必依赖任何手势：模拟器不派发握持事件、扳机也没有注入口。
     *
     * @return 一行给人看的结果（含是否真的抓着）
     */
    private fun releaseHudGrab(): String {
        val wasGrabbed = hudHubGrab.grabbed
        hudHubGrab.release()
        // 抓球期间自动收起被跳过 ⇒ 松手那一帧所有槽位都已过期，会"松手就收起"。重新起算 3 s。
        markDeckSeen()
        val result = "HUD ${if (wasGrabbed) "已松手" else "本来就没抓着"} · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 设球半径（`nav radius <米>`）。
     *
     * 走与平板设置页同一条写路径（[NavSphereSettings.setRadius]）：客户端钳位、
     * 持久化、界面读数都会跟着变 —— 验的是真链路，不是一份调试专用状态。
     *
     * @param radiusM 目标半径（米）
     */
    private fun setNavSphereRadius(radiusM: Float): String {
        val changed = navSphereSettings.setRadius(radiusM)
        val result =
            "NAV 半径${if (changed) "→" else "已是"}${navSphereSettings.radiusLabel()}" +
                "（球面线条角宽不变，位置仍以标定物为球心）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 设目标可见范围（`nav target visible <度>`，半角）。
     *
     * 走与平板设置页同一条写路径（[NavSphereSettings.setTargetVisibleHalfAngle]）：
     * 吸附、钳位、持久化、界面读数都会跟着变 —— 验的是真链路。
     *
     * @param halfAngleDegrees 目标可见半角（度）
     */
    private fun setNavTargetVisibleRange(halfAngleDegrees: Float): String {
        val changed = navSphereSettings.setTargetVisibleHalfAngle(halfAngleDegrees)
        val result =
            "NAV 目标可见范围${if (changed) "→" else "已是"}" +
                "${navSphereSettings.targetVisibleHalfAngleLabel()} · ${navTargetStatusText()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 开 / 关可见范围预览圆（`nav target preview on|off`）。
     *
     * 与拖滑块时走同一个瞬时开关（[NavSphereSettings.setTargetVisiblePreview]）：
     * 所以这里能看到的那条圆，与玩家按住滑块时看到的**是同一条**。
     *
     * @param active `true` = 显示
     */
    private fun setNavTargetPreview(active: Boolean): String {
        navSphereSettings.setTargetVisiblePreview(active)
        val result = "NAV 可见范围预览=${if (active) "开" else "关"} · ${navTargetStatusText()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 开 / 关导航球的**窗外侧镜像**（`nav portal on|off`）。
     *
     * 关掉时把已挂的实体**隐藏**（而不是只停更），因为"停更"会让它们停在上一帧的位置，
     * 看起来像幽灵。重新打开时会通过 `setWorldDecorator` 对现有窗补挂一遍。
     *
     * **2026-11-06 起产品默认不建立这层**（BUG-0047 方案 A：线材质不测深度，房间侧单一路径
     * 已能连续覆盖窗孔内外）。类与这条调试指令保留，供真机复核做 A/B。
     *
     * @param enabled `true` = 每扇舷窗的 Portal 世界里也画同一颗球
     */
    private fun setNavPortalMirror(enabled: Boolean): String {
        navPortalMirrorEnabled = enabled
        val layer = navSpherePortalLayer
            ?: return "NAV 窗外侧镜像 已停用（BUG-0047 方案 A：线条不测深度，房间侧单一路径覆盖）"
        if (enabled) {
            // 建 / 拆两个方向都要接：只接建的话，删掉一扇窗之后 mirrors 里那份引用永远留着，
            // `worldCount()` 会多报、每帧还会遍历已删除的世界（BUG-0027）
            space?.setWorldDecorator(navPortalDecorator(layer))
        } else {
            space?.setWorldDecorator(null)
            layer.render(null)
        }
        val result =
            "NAV 窗外侧镜像=${if (enabled) "开" else "关"}（已挂 ${layer.worldCount()} 扇窗）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 单独开关导航球**球面线条**（`nav lines on|off|auto`，见 BUG-0162）。
     *
     * ## 为什么需要与 `hud hide` 分开
     *
     * `hud hide` = "拍一张干净的场景图"，它会连同面板、边缘箭头一起收掉；
     * 但录像 / 取证恰恰要验**准星与逃逸圈**。一个总开关让"画面干净"与"验得到"互斥。
     * 现在线条有自己的覆盖值，`auto` 才回落到 `!hudPanelHidden` 的历史语义。
     *
     * @param visible `true` / `false` = 显式开 / 关；`null` = 跟随 `hudPanelHidden`
     * @return 一行确认文本（下一帧才生效：`linesVisible` 在 [updateNavSphere] 里读）
     */
    private fun setNavLinesVisible(visible: Boolean?): String {
        navLinesOverride = visible
        val result = "NAV 球面线条=${navLinesModeText(visible, hudPanelHidden)}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 显示 / 隐藏飞船标定物（`nav anchor show|hide`）。
     *
     * 隐藏时顺带松开抓握并清掉调试握持覆盖：否则"隐藏"之后模型虽然看不见，
     * 拖动状态机还在跟着射线跑，重新显示时会突然出现在别处。
     *
     * @param visible `true` = 显示（且可抓）
     */
    private fun setNavAnchorVisible(visible: Boolean): String {
        navSphereSettings.setAnchorVisible(visible)
        if (!visible) {
            navAnchorGripOverride = false
            navAnchorDrag.release()
        }
        val result =
            "NAV 标定物=${if (visible) "显示（可抓）" else "隐藏（不可抓）"} · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 把标定物摆到玩家正前方（`nav anchor place [前向米]`）。
     *
     * 只改位置，不改姿态（姿态恒等于飞船姿态，见 [updateNavSphere]）。
     *
     * @param forwardM 前向距离（米）；`null` = 默认 [NAV_ANCHOR_DEFAULT_FORWARD_M]
     */
    private fun placeNavAnchorInFront(forwardM: Float?): String {
        val viewer = currentViewerPose()
        val distance = (forwardM ?: NAV_ANCHOR_DEFAULT_FORWARD_M).coerceIn(0.3f, 5f)
        val horizontal =
            Vec3(viewer.forward.x, 0f, viewer.forward.z).normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        navAnchorPositionM =
            viewer.eyeM + horizontal * distance + Vec3.UP * (-NAV_ANCHOR_DEFAULT_BELOW_EYE_M)
        val result = "NAV 标定物摆到正前方 ${"%.2f".format(distance)} m · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 直接设标定物的 Stage 坐标（`nav anchor pos <x> <y> <z>`）。
     *
     * @param xM Stage `+X`（米，右）
     * @param yM Stage `+Y`（米，上）
     * @param zM Stage `+Z`（米，后）
     */
    private fun setNavAnchorPosition(xM: Float, yM: Float, zM: Float): String {
        navAnchorPositionM = Vec3(xM, yM, zM)
        val result = "NAV 标定物位置 → ($xM, $yM, $zM) · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 设标定物（= 模型 = 飞船在房间里）的姿态（`nav anchor rot <方位°> <俯仰°> <滚转°>`）。
     *
     * 写的是 **`Δ`**（船体 → 舱室）：模型与导航球准星会转，**窗外星空不动** ——
     * 这条就是"抓握标定"的等价操作（ADR-0015 §4.6 / 不变式 I3）。
     * 想转船头看窗外，用 `turn <偏航> <俯仰> <翻滚>`（写 `R`）。
     *
     * @return 一行回执；飞行会话还没建好时说明缺什么前置
     */
    private fun setNavAnchorRotation(azimuthDegrees: Float, pitchDegrees: Float, rollDegrees: Float): String {
        val session = flight
            ?: return "NAV: 飞行会话还没建好（等房间扫描完成，或先发 `arrival`）"
        val modelAttitude =
            NavSphereGeometry.attitudeFromEulerDegrees(
                azimuthDegrees = azimuthDegrees,
                pitchDegrees = pitchDegrees,
                rollDegrees = rollDegrees,
            )
        session.setModelAttitude(modelAttitude)
        navAnchorAttitude = session.state.value.modelAttitude
        val result =
            "NAV 模型姿态(Δ) → 方位 ${"%.1f".format(azimuthDegrees)}° " +
                "俯仰 ${"%.1f".format(pitchDegrees)}° 滚转 ${"%.1f".format(rollDegrees)}°" +
                "（窗外星空不随本指令转；要转星空用 `turn`）· " +
                navStatusLine()
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 把准星对准**面积最大**舷窗的窗心（`nav aim window`）。
     *
     * 窗心取自 [PortholeScene.viewportSnapshot]，与窗内画面是同一个视口，
     * 所以"对准窗心"就等于"准星会出现在窗口正中"，不必再对窗框做点内判定。
     * 多窗时按半宽×半高取整墙风挡，避免落到观察小窗上。
     */
    private fun aimNavReticleAtWindow(): String {
        val viewport =
            largestPortholeViewport()?.second
                ?: return "NAV: 现在没有舷窗（等房间扫描建出窗，或先在平板里建一扇）"
        return aimNavReticleAt(
            Vec3(
                viewport.centerM.x.toFloat(),
                viewport.centerM.y.toFloat(),
                viewport.centerM.z.toFloat(),
            ),
        )
    }

    /**
     * 锚点机头对齐面积最大舷窗的窗外法线（`nav face window`）。
     *
     * 窗外 = `−normalAxis`（[WindowViewport.normalAxis] 朝房间内）。
     * 写 [FlightState.modelAttitude]（`Δ`），窗外星空不动。
     */
    private fun faceNavAnchorAtLargestWindow(): String {
        val session = flight ?: return "NAV: 飞行会话还没建好（等房间扫描完成，或先发 `arrival`）"
        val (windowId, viewport) =
            largestPortholeViewport()
                ?: return "NAV: 现在没有舷窗（等房间扫描建出窗，或先在平板里建一扇）"
        val outward =
            Vec3(
                (-viewport.normalAxis.x).toFloat(),
                (-viewport.normalAxis.y).toFloat(),
                (-viewport.normalAxis.z).toFloat(),
            )
        if (outward.lengthSquared() < 0.5f) {
            return "NAV: 窗=$windowId 法线退化，未改姿态"
        }
        session.setModelAttitude(FlightQuat.facing(outward.normalized()))
        navAnchorAttitude = session.state.value.modelAttitude
        val euler = NavSphereGeometry.shipEulerDegrees(session.state.value.modelAttitude)
        val nose = session.state.value.headingInRoom()
        val noseDotOutward = Vec3.dot(nose, outward.normalized())
        val result =
            "NAV 机头正对大窗 id=$windowId " +
                "半尺寸=${"%.2f".format(viewport.halfWidthM)}x${"%.2f".format(viewport.halfHeightM)} m " +
                "窗外=${outward.normalized().describe()} " +
                "机头·窗外=${"%.3f".format(noseDotOutward)} " +
                "Δ=方位 ${"%.1f".format(euler.azimuthDegrees)}° " +
                "俯仰 ${"%.1f".format(euler.pitchDegrees)}° " +
                "滚转 ${"%.1f".format(euler.rollDegrees)}° · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 当前面积最大的舷窗（半宽 × 半高）；无窗时 `null`。
     *
     * 整墙风挡通常远大于五向观察窗，用面积挑大窗不必记 id。
     */
    private fun largestPortholeViewport(): Pair<Long, WindowViewport>? {
        val snapshot = scene?.viewportSnapshot().orEmpty()
        if (snapshot.isEmpty()) return null
        return snapshot.maxByOrNull { (_, viewport) ->
            viewport.halfWidthM * viewport.halfHeightM
        }?.let { it.key to it.value }
    }

    /**
     * 解出"眼睛看到准星落在 [targetM] 方向上"的船体姿态并写回飞行会话（`nav aim`）。
     *
     * ## 为什么不能直接把船头转向目标
     *
     * 准星在**球面**上（离球心 = 半径），而玩家的眼睛不在球心（球心 = 标定物，在眼下方
     * 0.28 m、前方 0.8 m）。把船头对准目标只能保证"从球心看"准星在目标方向上，
     * 从眼睛看会差一个 `|锚点−眼| / 距离` 量级的角度 —— 1 m 偏移在 4 m 外就是 14°，
     * 足够把准星推出窗框。
     *
     * 所以解的是共线条件：`anchor + R·f` 与 `eye→target` 同向。
     * 令 `d = anchor − eye`、`ŵ` = 单位目标方向，解 `|t·ŵ − d| = R`：
     * `t = (ŵ·d) + sqrt((ŵ·d)² − |d|² + R²)`（取大根 = 球面的远侧交点），
     * 再 `f = (t·ŵ − d) / R`。
     *
     * @param targetM 目标世界点（Stage 坐标，米）
     * @return 一行回执；无解时说明原因（不抛异常 —— 调试指令不该崩应用）
     */
    private fun aimNavReticleAt(targetM: Vec3): String {
        val session = flight ?: return "NAV: 飞行会话还没建好（等房间扫描完成，或先发 `arrival`）"
        val eye = eyePositionM
        val radius = navSphereSettings.radiusM
        val anchor = navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose())
        val toTarget = targetM - eye
        val distance = toTarget.length()
        if (distance < AIM_MIN_DISTANCE_M) {
            return "NAV: 目标点离眼睛只有 ${"%.2f".format(distance)} m，方向没有意义"
        }
        val unitTarget = toTarget * (1f / distance)
        val offset = anchor - eye
        val alongAxis = Vec3.dot(unitTarget, offset)
        val factor = offset.lengthSquared() - radius * radius
        val discriminant = alongAxis * alongAxis - factor
        if (discriminant < 0f) {
            // 眼睛到球心的距离大于半径 ⇒ 从眼睛看，整个球面都在某个锥里，
            // 目标方向落在这个锥外 —— 此时无论如何转都盖不住目标，如实说明
            return "NAV: 准星够不到这个方向（眼到球心 ${"%.2f".format(offset.length())} m " +
                "大于半径 ${"%.2f".format(radius)} m，需先 `nav radius` 放大）"
        }
        val reach = alongAxis + kotlin.math.sqrt(discriminant)
        val forward = (unitTarget * reach - offset).normalized()
        if (forward.lengthSquared() < 0.5f) return "NAV: 解出的船头方向退化，未改动姿态"
        // `nav aim window` 是"把准星挪到窗心" = 抓握标定的等价操作 ⇒ 只写 `Δ`。
        // 窗外星空不动（ADR-0015 §4.6），所以这条指令看到的现象是"准星扫过去、天空没事"。
        session.setModelAttitude(FlightQuat.aligning(Vec3.FORWARD, forward))
        navAnchorAttitude = session.state.value.modelAttitude
        val euler = NavSphereGeometry.shipEulerDegrees(session.state.value.modelAttitude)
        // 复核：眼睛看到的准星方向与目标方向的夹角。0.00° 才说明解对了，
        // 与"准星在房间里 = Δ·(−Z)"这条一致性一起构成这条指令的自证。
        val reticleWorld = anchor + session.state.value.headingInRoom() * radius
        val offAngle =
            NavSphereGeometry.angleBetweenDegrees(
                (reticleWorld - eye).normalized(),
                unitTarget,
            )
        val result =
            "NAV 准星对准 ${targetM.describe()} → 方位=${"%.1f".format(euler.azimuthDegrees)}° " +
                "俯仰=${"%.1f".format(euler.pitchDegrees)}° 滚转=${"%.1f".format(euler.rollDegrees)}° · " +
                "眼到准星角差=${"%.2f".format(offAngle)}° · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `porthole side` 的读数：每扇窗从哪一侧看、现在显示哪块面。
     *
     * 判据与渲染侧同源（[PortholeScene.faceSideSnapshot]），所以这条读数能直接用来
     * 确认"站到房间外之后窗面确实换成了玻璃"。
     *
     * @param normalOffsetM 假设眼位相对窗心沿法线的偏移（米，正 = 房间内）；
     *   给定时额外算"若眼睛在那里会显示哪一面"
     * @param absoluteProbeM 假设眼位的绝对坐标（Stage 米）；与 [normalOffsetM] 互斥
     */
    private fun portholeSideLine(
        normalOffsetM: Float? = null,
        absoluteProbeM: Vec3? = null,
    ): String {
        val scene = scene ?: return "舷窗：场景未就绪"
        val sides = scene.faceSideSnapshot()
        val roomSigns = scene.roomSideSnapshot()
        val presentations = scene.facePresentationLines()
        // 实际呈现类型单独取：离墙窗两侧都是玻璃，用"判定侧"猜呈现会把它误报成星空
        val faceModes = scene.faceModeSnapshot()
        val viewports = scene.viewportSnapshot()
        if (viewports.isEmpty()) return "舷窗：当前没有舷窗"
        val eye = currentEyePositionM()
        val parts =
            viewports.entries.map { (id, viewport) ->
                val center =
                    Vec3(
                        viewport.centerM.x.toFloat(),
                        viewport.centerM.y.toFloat(),
                        viewport.centerM.z.toFloat(),
                    )
                val normal =
                    Vec3(
                        viewport.normalAxis.x.toFloat(),
                        viewport.normalAxis.y.toFloat(),
                        viewport.normalAxis.z.toFloat(),
                    )
                val signedM = Vec3.dot(eye - center, normal)
                // 房间侧标定符号：墙面法线朝外时它是一，读数才不会把"房间里"说成"背面"
                val roomSign = roomSigns[id] ?: 1f
                val roomSideM = signedM * roomSign
                val fromRoom = sides[id] ?: (roomSideM >= 0f)
                // 几何侧与判定侧分开写：强制模式下两者会不一致，混成一个词会读错
                val geometrySide = if (roomSideM >= 0f) "房间侧" else "背面"
                val real =
                    "窗=$id 距窗面=${"%.2f".format(roomSideM)} m（几何=$geometrySide）" +
                        " 判定=${if (fromRoom) "房间侧" else "背面"}" +
                        " 显示=${faceModes[id] ?: "未知"}" +
                        " ${presentations.firstOrNull { it.startsWith("窗=$id ") }?.removePrefix("窗=$id ") ?: ""}"
                val probe = absoluteProbeM ?: normalOffsetM?.let { offsetM -> center + normal * offsetM }
                if (probe == null) return@map real
                // 用真实窗面位姿 + 真实消抖阈值试算：回答"站到那里会不会换成玻璃"
                val probeSideM = Vec3.dot(probe - center, normal) * roomSign
                val probeFromRoom = viewedFromRoomSide(probeSideM, previous = fromRoom)
                "$real · 假想眼位=${"%.2f".format(probeSideM)} m → " +
                    "${if (probeFromRoom == fromRoom) "不变" else "切到"}${if (probeFromRoom) "房间侧/星空" else "背面/玻璃"}"
            }
        val result =
            (scene.forcedFaceSide()?.let { forced -> "（强制=${if (forced) "房间侧" else "背面"}）" } ?: "") +
                "舷窗侧位 · " + parts.joinToString(" / ")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `porthole force` 的执行：切强制侧，并把执行后的真实状态回读一遍。
     *
     * 回读而不是回显参数：这条指令的用处是证明"背面真的摘了 Portal、窗面真的换成了玻璃"，
     * 所以回执必须带上窗数与强制侧，配合 logcat 里的 `已摘 Portal` / `视线侧=背面` 才算证据。
     *
     * @param fromRoom `true` = 房间侧；`false` = 背面；`null` = 恢复自动
     */
    private fun forcePortholeSideLine(fromRoom: Boolean?): String {
        val scene = scene ?: return "舷窗：场景未就绪"
        scene.forceFaceSide(fromRoom)
        val windows = scene.viewportSnapshot().keys
        if (windows.isEmpty()) return "舷窗：强制侧已设置，但当前没有舷窗"
        // 恢复自动时不读本帧快照：判定在 `updateFaceSide`（本帧稍后）才跑，现在读到的是旧值
        if (fromRoom == null) {
            val result = "舷窗强制 · 自动（下一帧按眼位重新判定）· 窗=${windows.joinToString(",")}"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        val presentations = scene.facePresentationLines()
        // 读实际呈现类型而不是"判定侧"：离墙窗两侧都是玻璃，用侧去猜会把玻璃说成星空
        val faceModes = scene.faceModeSnapshot()
        val parts =
            windows.map { id ->
                val shown = "窗=$id 显示=${faceModes[id] ?: "未知"}"
                val actual = presentations.firstOrNull { it.startsWith("窗=$id ") }
                if (actual == null) shown else "$shown（${actual.removePrefix("窗=$id ")}）"
            }
        val result =
            "舷窗强制 · ${if (fromRoom) "房间侧" else "背面"} · " +
                parts.joinToString(" / ") +
                (if (!fromRoom) "（logcat 判据：`眼睛在背面，Portal 已关闭`）" else "")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    // ==================================================================
    // 舷窗布置：落盘 / 恢复 / 移动 / 换墙 / 删除（P3-C1 · 缺口 #1 #2）
    // ==================================================================

    /**
     * 承载面的中文方位名。
     *
     * 只用于界面与日志：判定仍然只看法线分类（[SurfaceKind]），这里不做任何几何。
     *
     * @param kind 方位
     */
    private fun surfaceKindLabel(kind: SurfaceKind): String =
        when (kind) {
            SurfaceKind.FRONT -> "前墙"
            SurfaceKind.BACK -> "后墙"
            SurfaceKind.LEFT -> "左墙"
            SurfaceKind.RIGHT -> "右墙"
            SurfaceKind.FLOOR -> "地板"
            SurfaceKind.CEILING -> "天花板"
        }

    /**
     * 从存档恢复舷窗（**只尝试一次**）。
     *
     * ## 顺序要求
     *
     * 必须在任何 `install*Viewport`（默认整墙窗 / 演示布置）之前调用：那些函数只在
     * 注册表为空时动手，恢复排在后面就会被默认窗顶掉 —— 玩家每次重启看到的都是"出厂布置"。
     *
     * ## 房间变了怎么办
     *
     * [PortholeRegistryCodec.reconcileHosts] 按平面 id 对齐到**这一次**扫描的承载面；
     * 对不上的窗变成悬浮（保留平面坐标，窗外显示玻璃）。日志会逐扇打印，便于判"是房间变了
     * 还是存档坏了"。绝不把窗硬吸到另一面墙上：那会让玩家的布置看起来"自己跑了"。
     *
     * @param surfaces 本次房间扫描的承载面表
     */
    private fun restorePortholesIfNeeded(surfaces: RoomSurfaceSet) {
        if (usingDemoRoom) {
            // 演示房间是临时平台：真实存档里的平面 id 对不上它的四面墙，
            // 硬恢复只会把每扇窗都判成"房间变了"而转悬浮。这里直接跳过，
            // **也不置** `portholeRestoreAttempted` —— 之后真扫成功时还要能恢复。
            Log.i(TAG_EDITOR_HOST, "PORTHOLE-RESTORE: 演示房间不读存档（真实布置保持不变）")
            return
        }
        if (portholeRestoreAttempted) return
        portholeRestoreAttempted = true
        if (registry.snapshot().isNotEmpty()) return
        val snapshot = portholeStore.read() ?: return
        val available = surfaces.surfaces.map { it.hostPlane }
        val records = PortholeRegistryCodec.reconcileHosts(snapshot.records, available)
        registry.restore(records, snapshot.nextId)
        val detached = records.count { it.host == null }
        Log.i(
            TAG_EDITOR_HOST,
            "PORTHOLE-RESTORE: 已恢复 ${records.size} 扇（悬浮 $detached）下一id=${snapshot.nextId} " +
                "承载面=${available.size}",
        )
        if (detached > 0) {
            Log.w(
                TAG_EDITOR_HOST,
                "PORTHOLE-RESTORE: $detached 扇没匹配到原墙面（房间变了？）→ 转为悬浮；" +
                    "平面坐标保留，窗外显示玻璃",
            )
        }
        records.forEach { record -> Log.i(TAG_EDITOR_HOST, "PORTHOLE-RESTORE: ${describePortholeRecord(record)}") }
    }

    /**
     * 挂上"注册表变更 → 1 s 内落盘"的监听（幂等）。
     *
     * 默认窗 / 恢复结果本身也算一次待落盘内容：否则首次启动后玩家不动一下，
     * 存档永远是空的，重启仍然"没有窗"。
     */
    private fun attachPortholePersistence() {
        if (portholePersistenceAttached) return
        portholePersistenceAttached = true
        portholeSaveDirty = registry.snapshot().isNotEmpty()
        portholeSaveElapsedSeconds = 0f
        registry.addListener { markPortholeSavePending() }
    }

    /** 标记"布置变了"；真正的写入由 [persistPortholesIfDue] 节流。 */
    private fun markPortholeSavePending() {
        portholeSaveDirty = true
    }

    /**
     * 每帧检查是否该落盘（变更后最多 1 s 一次）。
     *
     * 不做"每次变更立刻写"：`SharedPreferences.commit()` 是同步 IO，
     * 连续按移动按钮会变成每帧一次磁盘写。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun persistPortholesIfDue(deltaSeconds: Float) {
        if (!portholeSaveDirty) return
        if (deltaSeconds > 0f) portholeSaveElapsedSeconds += deltaSeconds
        if (portholeSaveElapsedSeconds < PORTHOLE_SAVE_INTERVAL_SECONDS) return
        if (writePortholes(reason = "定时")) portholeSaveDirty = false
    }

    /**
     * 把当前注册表写成一份布置存档。
     *
     * 窗全被删掉时**清存档**而不是存一份空表：重启后存空表与没有存档走的是同一条
     * "装默认窗"路径，但清掉能让 `porthole list` 的"存档=无"读数与"玩家删光了"对上。
     *
     * @param reason 日志里的原因（`定时` / `指令` / `退出`）
     * @return 是否成功（或"本来就没有窗，已清空"）
     */
    private fun writePortholes(reason: String): Boolean {
        // 无论成功与否都清零计时：失败时下一轮再试（每秒一次），而不是每帧重试刷日志
        portholeSaveElapsedSeconds = 0f
        if (usingDemoRoom) {
            // 演示房间不落盘（缺口 #3）：否则玩家在临时平台上挪一下窗，
            // 真实存档就被演示几何覆盖了。清掉待写标记，避免每秒重复尝试。
            if (portholeSaveDirty) {
                Log.i(TAG_EDITOR_HOST, "PORTHOLE-SAVE: $reason 跳过 —— 演示房间不写存档")
            }
            portholeSaveDirty = false
            return false
        }
        val records = registry.snapshot()
        if (records.isEmpty()) {
            portholeStore.clear()
            return true
        }
        val written =
            portholeStore.write(PortholeSnapshot(records = records, nextId = registry.peekNextId()))
        Log.i(
            TAG_EDITOR_HOST,
            "PORTHOLE-SAVE: $reason 落盘 窗=${records.size} 下一id=${registry.peekNextId()} " +
                "结果=${if (written) "成功" else "失败"}",
        )
        return written
    }

    /** 一扇窗的一行可读描述（清单 / 换墙回执共用）。 */
    private fun describePortholeRecord(record: PortholeRecord): String {
        val wall =
            record.host?.let { host ->
                val surface = roomSurfaces?.surfaces?.firstOrNull { it.planeId == host.planeId }
                val label = surface?.let { surfaceKindLabel(it.kind) } ?: "?"
                "$label(平面=${host.planeId.value})"
            } ?: "悬浮"
        val geometry =
            when (record.state) {
                PortholeState.REAL -> "轮廓=${record.outline.size}点"
                else -> "图元=${record.shapes.size}"
            }
        return "#${record.id} ${record.state.name} $geometry " +
            "重心=(${formatMeters(record.anchor.x)},${formatMeters(record.anchor.y)})m 墙=$wall"
    }

    /** 按 id 回读一行（指令执行后的真实状态，不是回显参数）。 */
    private fun describePortholeById(id: Long): String =
        registry.find(id)?.let { describePortholeRecord(it) } ?: "#$id 不存在"

    /**
     * `porthole list`：清单 + 存档概况 + 注册表监听数。
     *
     * 监听数（缺口 #34）是"场景重建有没有成对摘监听"的唯一可读数：正常应为 **1**
     * （当前这一份场景）。反复 `room retry` / `room demo` 后它若在涨，说明旧场景没销毁。
     * 重启前后各打一遍即可逐项对比。
     */
    private fun portholeListLine(): String {
        val records = registry.snapshot().sortedBy { it.id }
        val stored = portholeStore.read()
        val storedPart = stored?.let { "存档=${it.records.size} 扇" } ?: "存档=无"
        val listenerPart = "监听=${registry.listenerCount}"
        val result =
            if (records.isEmpty()) {
                "舷窗清单 · 0 扇 · $storedPart · $listenerPart"
            } else {
                "舷窗清单 · ${records.size} 扇 · 下一id=${registry.peekNextId()} · $storedPart · " +
                    "$listenerPart · " +
                    records.joinToString(" / ") { describePortholeRecord(it) }
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /** `porthole move <id> <dx> <dy>`：平移一扇窗（与平板按钮同一条规则）。 */
    private fun portholeMoveLine(id: Long, deltaXM: Float, deltaYM: Float): String {
        val result = session.moveWindow(id, Point2(deltaXM, deltaYM))
        val line =
            when (result) {
                WindowMoveResult.MOVED ->
                    "舷窗移动 · #$id Δ=(${formatMeters(deltaXM)},${formatMeters(deltaYM)})m · " +
                        describePortholeById(id)
                WindowMoveResult.DETACHED_OUT_OF_WALL ->
                    "舷窗移动 · #$id 重心出墙 → **已脱离墙面**（host=null）· " + describePortholeById(id)
                WindowMoveResult.NOT_FOUND -> "舷窗移动失败：没有 #$id"
            }
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /**
     * `porthole undo` / `porthole redo`：撤销或重做一步编辑。
     *
     * 与平板「保存与融合」页的两颗按钮共用 `PortholeEditSession` 的方法；
     * 回执带"还剩几步"，这样在模拟器里连按 20 次 undo 就能逐条核对。
     *
     * @param redo true = 重做，false = 撤销
     */
    private fun portholeUndoLine(redo: Boolean): String {
        val acted = if (redo) session.redo() else session.undo()
        // 撤销会改编辑指向，界面镜像必须跟上（否则面板显示"在编辑一扇不存在的窗"）
        if (acted) state?.syncEditingIdFromSession()
        val line =
            if (!acted) {
                if (redo) "舷窗重做：没有可重做的编辑" else "舷窗撤销：没有可撤销的编辑"
            } else {
                val direction = if (redo) "重做" else "撤销"
                "舷窗$direction 1 步 · 可撤销=${session.history.undoDepth} " +
                    "可重做=${session.history.redoDepth} · ${portholeListLine()}"
            }
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /**
     * `porthole stack <n>`：连续「叠加一块」n 次（与平板按钮同一条代码）。
     *
     * 缺口 #31 的两个判据在这里可读：
     * - **不无限叠加**：图元数停在 `MAX_SHAPES_PER_WINDOW`，回执里最后一句是"最多 6 块"；
     * - **叠到上限不越界**：`describePortholeRecord` 打出窗的重心，叠满时它仍应落在墙的
     *   半宽 / 半高之内（夹取生效，窗没有变成 `host=null`）。
     *
     * 没有编辑中的窗时第一次调用会「新建一扇」（按钮的同一行为），所以它自带完整前置。
     *
     * @param count 叠加次数（解析层已限 1..`MAX_PORTHOLE_STACK`）
     */
    private fun portholeStackLine(count: Int): String {
        val editor = state
            ?: return "舷窗叠加失败：编辑器还没建（等房间扫描就绪）".also {
                Log.w(TAG_EDITOR_HOST, it)
            }
        val before = editor.currentRecord?.shapes?.size ?: 0
        repeat(count) { editor.addShapeToCurrent() }
        val record = editor.currentRecord
        val after = record?.shapes?.size ?: 0
        val line =
            buildString {
                append("舷窗叠加 · 请求 $count 次 → 图元 $before→$after（上限 $MAX_SHAPES_PER_WINDOW）")
                append(" · 回执=${editor.notice ?: "无"}")
                record?.let { append(" · ${describePortholeRecord(it)}") }
            }
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /**
     * `porthole attach <id> <方位>`：换到另一面承载面。
     *
     * 落点 = 原重心夹进目标墙（留 [PORTHOLE_WALL_ANCHOR_MARGIN_M] 边距）；
     * 回执里的 `host` 必须非空 —— 这就是计划里"移动后的窗确实附到新墙"的判据。
     */
    private fun portholeAttachLine(id: Long, wallKind: String): String {
        val record = registry.find(id) ?: return "舷窗换墙失败：没有 #$id".also { Log.w(TAG_EDITOR_HOST, it) }
        val kind =
            runCatching { SurfaceKind.valueOf(wallKind) }.getOrNull()
                ?: return "舷窗换墙失败：未知方位 $wallKind".also { Log.w(TAG_EDITOR_HOST, it) }
        val surface =
            roomSurfaces?.surfaces?.firstOrNull { it.kind == kind }
                ?: return "舷窗换墙失败：这次扫描没有${surfaceKindLabel(kind)}".also {
                    Log.w(TAG_EDITOR_HOST, it)
                }
        val anchor = clampIntoWall(record.anchor, surface.hostPlane, PORTHOLE_WALL_ANCHOR_MARGIN_M)
        val result = session.attachWindowTo(id, surface.hostPlane, anchor)
        val line =
            when (result) {
                WindowAttachResult.ATTACHED ->
                    "舷窗换墙 · #$id → ${surfaceKindLabel(kind)}(平面=${surface.planeId.value}) · " +
                        describePortholeById(id)
                WindowAttachResult.OUT_OF_WALL -> "舷窗换墙失败：落点不在${surfaceKindLabel(kind)}内"
                WindowAttachResult.NOT_FOUND -> "舷窗换墙失败：没有 #$id"
            }
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /** `porthole delete <id>`：删除一扇窗（真实窗也可以）。 */
    private fun portholeDeleteLine(id: Long): String {
        val removed = session.deleteWindow(id)
        val line =
            if (removed) {
                "舷窗删除 · #$id 已移除，剩 ${registry.snapshot().size} 扇"
            } else {
                "舷窗删除失败：没有 #$id"
            }
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /** `porthole save`：立刻落盘（重启回读判据的前提）。 */
    private fun portholeSaveNowLine(): String {
        if (usingDemoRoom) {
            return "舷窗落盘 · 跳过 —— 演示房间不写存档（窗=${registry.snapshot().size}）".also {
                Log.i(TAG_EDITOR_HOST, it)
            }
        }
        val ok = writePortholes(reason = "指令")
        portholeSaveDirty = !ok
        val stored = portholeStore.read()
        val line =
            "舷窗落盘 · 窗=${registry.snapshot().size} 结果=${if (ok) "成功" else "失败"} · " +
                (stored?.let { "存档=${it.records.size} 扇" } ?: "存档=无")
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /** `porthole clear`：清掉落盘布置（当前这轮仍生效）。 */
    private fun portholeClearSaveLine(): String {
        portholeStore.clear()
        portholeSaveDirty = false
        val line = "舷窗存档已清空（当前 ${registry.snapshot().size} 扇仍在本轮生效）；重启回默认布置"
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /**
     * `room surfaces` 的读数：承载面准入（缺口 #32）。
     *
     * 输出三段，都在一行里：墙「扫到 N / 准入 M」+ 被拒的每块"方位 + 原因"、
     * 地板与天花板"准入 / 被拒"、以及最终编进承载面表的方位列表。
     * 判据本身在 `room/HostSurfaceRules.kt`（纯函数、有单测），这里只负责把结论打出来。
     */
    private fun roomSurfacesLine(): String {
        val current = scan
            ?: return "ROOM-SURFACES: 还没有扫描结果（先 room retry 或 room demo）".also {
                Log.i(TAG_EDITOR_HOST, it)
            }
        val reference = floorReferenceYOf(current.horizontalSurfaces)
        val walls = current.walls
        val admittedWalls = current.hostWalls()
        val rejectedWalls =
            walls.filter { it.rejection() != null }.joinToString(separator = "; ") { wall ->
                "${wallFacingTextOf(wallFacingOf(wall.normal))} ${wall.describe()} 原因=${wall.rejection()?.describe()}"
            }
        val horizontals =
            current.horizontalSurfaces.joinToString(separator = "; ") { surface ->
                val rejection = surface.rejection(reference)
                val verdict = rejection?.let { "拒绝(${it.describe()})" } ?: "准入"
                "${surface.kind.name}@y=${surface.center.y.round2()}m $verdict"
            }
        val facing =
            roomSurfaces?.surfaces?.joinToString(separator = ",") { it.kind.name } ?: "无"
        val line =
            "ROOM-SURFACES: 墙 ${walls.size}→准入 ${admittedWalls.size}" +
                (if (rejectedWalls.isEmpty()) "" else " 拒绝[$rejectedWalls]") +
                " · 水平面[$horizontals] 地板基准=${reference?.round2() ?: "无"}m" +
                " · 承载面=$facing 演示=${if (usingDemoRoom) "是" else "否"}"
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /** 方位的中文名（只用于调试回执与日志，界面文案另有资源）。 */
    private fun wallFacingTextOf(facing: WallFacing): String =
        when (facing) {
            WallFacing.FRONT -> "前墙"
            WallFacing.BACK -> "后墙"
            WallFacing.LEFT -> "左墙"
            WallFacing.RIGHT -> "右墙"
        }

    /**
     * `room status` 的读数：四态 / 墙数 / 来源 / 理由 / 是否演示房间 / 编辑器是否已建。
     *
     * 缺口 #3 的验收判据（"断开网格时进无墙态并可重试，不永久正在扫描"）在这行里可读：
     * `相位=NO_WALL` 表示扫描已经**结束**在失败态，而不是还在扫。
     */
    private fun roomScanStatusLine(): String {
        val geometry =
            scan?.let { "几何=墙${it.walls.size}/水平面${it.horizontalSurfaces.size}" } ?: "几何=无"
        val editor = if (state == null) "编辑器=未建" else "编辑器=已建(${registry.snapshot().size} 扇)"
        // 过渡页的出口直接读同一个纯函数，这样日志能证明"玩家此刻能点哪几个按钮"。
        val gate = scanGateCopy(roomScanStatus)
        val buttons =
            gate.actions.joinToString(separator = ",") {
                when (it) {
                    ScanGateAction.RETRY_SCAN -> "重新扫描"
                    ScanGateAction.USE_DEMO_ROOM -> "演示房间"
                }
            }
        val line =
            "ROOM: ${roomScanStatus.readout()} 演示=${if (usingDemoRoom) "是" else "否"} " +
                "$geometry $editor 重试令牌=$roomScanRetryToken " +
                "过渡页=${gate.title} 出口=${buttons.ifEmpty { "无" }}"
        Log.i(TAG_EDITOR_HOST, line)
        return line
    }

    /** 米 → 两位小数的文本（只用于读数）。 */
    private fun formatMeters(value: Float): String = String.format(Locale.US, "%.3f", value)

    /**
     * `surface gpu ...` 的执行：把指令转给 [PlanetSurfaceGpuProbe]。
     *
     * 顺序固定为 preset → 显隐 → debug：换预置会重写全部 31 个端口，
     * 若先写 debug 再换预置，debug 会被预置那次写入覆盖（`applyParameters` 用内部
     * `debugMode` 字段，实际上不会丢；这里保持"结构 → 开关"的书写顺序，读日志更顺）。
     *
     * @param command 三个可选动作
     * @return 一行回执（探针不存在时说明需要哪个编译期开关）
     */
    private fun planetSurfaceProbeLine(command: DebugCommand.TunePlanetSurfaceProbe): String {
        val parts = mutableListOf<String>()
        val porthole = space
        command.product?.let { enabled ->
            val now = porthole?.setProductShaderSurfaceEnabled(enabled)
            parts += if (now == null) {
                "SURFACE-GPU: 产品窗面不可切换（舷窗空间未就绪）"
            } else {
                "SURFACE-GPU: 产品窗面 GPU=${if (now) "开" else "关（改走 CPU 光栅）"}"
            }
        }
        command.preset?.let { parts += PlanetSurfaceGpuProbe.setPreset(it) }
        command.halo?.let { enabled ->
            val result = porthole?.setSkyDiscHaloEnabled(enabled)
            parts +=
                result
                    ?: "SURFACE-HALO: 没有在画的圆面（先用 `face window body 2` 让天体进锥）"
        }
        if (command.visible != null || (parts.isEmpty() && command.debugMode == null)) {
            val status = PlanetSurfaceGpuProbe.setVisible(command.visible)
            val productOn = porthole?.isProductShaderSurfaceEnabled() ?: true
            parts += status + "（产品 GPU=${if (productOn) "开" else "关"}）"
            porthole?.surfaceBandStatusText()?.let { parts += it }
            porthole?.skyDiscStatesText()?.let { parts += it }
            surfaceBandReadout?.let { parts += it }
        }
        command.debugMode?.let { mode ->
            parts += PlanetSurfaceGpuProbe.setDebugMode(mode)
            // 产品窗面同一档：探针是另一块四边形、另一套参数，回答不了"这一扇窗为什么发白"。
            porthole?.setProductShaderDebugMode(mode)?.let { parts += it }
        }
        val result = parts.joinToString(" / ")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `shear curtain normal|flip` 的执行：把红移 / 蓝移水幕相对航向翻 180°。
     *
     * ## 为什么这条调试指令不能"顺手影响产品路径"
     *
     * 只写 [shearCurtainFlipped] 一个字段，下一帧 [advanceWarpShear] 换朝向时读它；
     * 没有任何产品状态依赖这个字段，`normal` 立刻恢复原观感。
     *
     * @param flipped `true` = 翻转（舷窗看见船尾红幕）；`false` = 恢复常态
     * @return 一行回执（含当前是否处于疾驰档，避免"翻了但根本没画"被读成"红幕是黑的"）
     */
    private fun setShearCurtainFlipLine(flipped: Boolean): String {
        shearCurtainFlipped = flipped
        val result =
            "红移水幕朝向 · ${if (flipped) "翻转 180°（舷窗看到船尾红幕）" else "常态（正前蓝、正后红）"}" +
                " · 疾驰档=${if (warpShearActive) "是" else "否"}" +
                " · 淡入=${String.format(Locale.US, "%.2f", shearCurtainFade)}"
        Log.i(TAG_EDITOR_HOST, "WARP-SHEAR: $result")
        return result
    }

    /**
     * `shear tier <档位名|auto>` 的执行：只覆盖**水幕**按哪一档画。
     *
     * 覆盖值要到下一次重建（≤ [WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS]）才落到画面上，
     * 所以回执里把"下一帧生效"写出来，避免误读成"指令没执行"。
     *
     * @param tier 覆盖档位；`null` = 恢复按真实档位画
     * @return 一行回执（含真实档位，便于核对"覆盖值与真实档位不同"）
     */
    private fun setShearCurtainTierLine(tier: ThrottleTier?): String {
        shearCurtainTierOverride = tier
        val realTier = flight?.tier()
        val shownTier = tier ?: realTier ?: WarpShearVision.MIN_TIER
        val result =
            "水幕档位覆盖 · ${tier?.name ?: "auto（按真实档位）"}" +
                " · 真实档位=${realTier?.name ?: "—"}" +
                " · 疾驰档=${if (warpShearActive) "是" else "否"}" +
                " · 边缘=${String.format(Locale.US, "%.1f", WarpRedshiftCurtain.rimAngleDegOf(shownTier))}°" +
                " · 破碎=${String.format(Locale.US, "%.2f", WarpRedshiftCurtain.edgeBreakupOf(shownTier))}" +
                " · 波速=${String.format(Locale.US, "%.2f", WarpRedshiftCurtain.waveSpeedRadPerSecond(shownTier))}" +
                " · 渐变=${WarpRedshiftCurtain.TRANSITION_SECONDS.toInt()}s 内到位"
        Log.i(TAG_EDITOR_HOST, "WARP-SHEAR: $result")
        return result
    }

    /**
     * `render tier` 的执行：打一行活跃度读数。
     *
     * 判定在帧循环最前面跑（`cullInactiveWindows`），所以这里读到的是**本帧的结论**。
     */
    private fun renderTierStatusLine(): String {
        val scene = scene ?: return "活跃度：场景未就绪"
        val result = "活跃度 · ${scene.activityStatusText()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `render tier force <a|b|c|auto>` 的执行：写强制档并回读下一帧的判定依据。
     *
     * 强制档要等**下一帧**的 `cullInactiveWindows` 才落到呈现上，所以回执里说清这一点，
     * 不要让人以为指令执行完画面立刻变了。
     *
     * @param tier 目标档位；`null` = 恢复自动
     */
    private fun forceWindowActivityTierLine(tier: WindowActivityTier?): String {
        val scene = scene ?: return "活跃度：场景未就绪"
        scene.forceActivityTier(tier)
        val windows = scene.viewportSnapshot().keys
        val result =
            "活跃度强制 · ${tier?.name ?: "自动（按头朝向）"} · 窗=${windows.joinToString(",")}" +
                "（下一帧生效；logcat 判据：`活跃度 id=… DORMANT`）"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 注入一次"眼位不可信"（`render trust drop`），或清掉尚未消费的注入标记。
     *
     * 只设标记、不改场景：真正的效果发生在下一帧 [activityPoseSample] 与
     * `cullInactiveWindows` 里。所以回执必须说清"下一帧生效"以及怎么判断，
     * 否则会有人以为指令没生效。
     *
     * @param drop `true` = 下一帧报不可信；`false` = 取消尚未消费的注入
     * @return 一行回执
     */
    private fun eyeTrustProbeLine(drop: Boolean): String {
        dropEyeTrustOnce = drop
        val result =
            if (drop) {
                "眼位注入 · 下一帧按不可信上报（分级停用一帧，随后进入 " +
                    "0.40 s 恢复防抖）· logcat 判据：`分级状态 DISTRUSTED` 与 " +
                    "`分级状态 RECOVERING`"
            } else {
                "眼位注入 · 已取消（按真实采样判档）"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 把分级渲染设置（注视分区开关 + 半角）灌进场景，**只在值真的变了时**写一次。
     *
     * 每帧调用，但正常路径是一次 Float 比较。值变化时同时清注视方向平滑器：
     * 半角一变，平滑器里那一份旧方向就成了"上一套参数的产物"，会拖一帧旧档位。
     */
    private fun applyGazePartitionIfNeeded() {
        val scene = scene ?: return
        val desired = foveationSettings.effectiveGazeHalfAngleDeg
        if (desired == appliedGazeHalfAngleDeg) return
        appliedGazeHalfAngleDeg = desired
        scene.setGazePartition(desired)
        gazeSmoother.reset()
        worldContentTierGate.reset()
        // 开了注视分区才可能出现 B 档窗，也就才可能需要"轻量星点"：
        // 提前预建，避免第一次降档时在主线程现建一份网格（那是一次几百毫秒的卡顿）
        if (desired != null) space?.prepareLightStarPoints()
    }

    /**
     * `render gaze` 的执行：打一行注视分区读数。
     *
     * 读数里同时给出**平滑后的注视方向**与每扇窗的夹角，这样"档位看起来不对"时
     * 能分清是方向错了（平滑器 / 头姿）还是阈值错了（半角 / 迟滞）。
     */
    private fun renderGazeStatusLine(): String {
        val scene = scene ?: return "注视分区：场景未就绪"
        val gaze = gazeSmoother.current()
        val gazeText =
            if (gaze == null) {
                "未初始化"
            } else {
                "(${"%.2f".format(gaze.x)}, ${"%.2f".format(gaze.y)}, ${"%.2f".format(gaze.z)})"
            }
        val result =
            "注视分区 · ${foveationSettings.gazePartitionLabel()} · " +
                "眼动=${if (foveationSettings.eyeTrackingAvailable) "有" else "无"} · " +
                "平滑方向=$gazeText · ${scene.activityStatusText()}${starDustBakeCountsText()}" +
                worldContentTierText()
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 世界级内容档读数（`render gaze` 的尾巴，用来验证"整层降配"有没有真的生效）。
     *
     * 输出的是**当前落地的档**（不是判定器内部的计时状态）：判断降档是否生效要看它，
     * 判断"为什么还没降"要看有没有 A 档窗 —— 那句在 `scene.activityStatusText()` 里。
     */
    private fun worldContentTierText(): String {
        val tier = space?.worldContentTierOf() ?: return ""
        val raster = space?.surfaceRasterStatsOf()
        val rasterText = if (raster == null) "" else " · $raster"
        return " · 世界内容档=${tier.name}$rasterText"
    }

    /**
     * 逐窗重烘次数（`render gaze` 的尾巴，用来验证 B 档真的降了频）。
     *
     * 输出的是**累计次数**：两次读数相隔 N 秒，差值除以 N 就是该窗的 Hz。
     * 不在这里算 Hz 是因为读数没有稳定的采样间隔（人工发指令），算出来会被当成性能指标。
     */
    private fun starDustBakeCountsText(): String {
        val dust = starDustRig ?: return ""
        if (dust.windowCount == 0) return ""
        val counts =
            (0 until dust.windowCount).joinToString("/") { index -> dust.bakeCountOf(index).toString() }
        return " · 重烘次数（窗1..${dust.windowCount}）=$counts 合计=${dust.bakeCount}"
    }

    /**
     * `render gaze on|off` 的执行：拨注视分区开关。
     *
     * 写的是 [foveationSettings]（与平板开关同一条写路径），回执里说清下一帧生效。
     *
     * @param enabled `true` = 按注视方向分 A/B 档
     */
    private fun setGazePartitionLine(enabled: Boolean): String {
        val changed = foveationSettings.setGazePartitionEnabled(enabled)
        val result =
            "注视分区 · ${if (enabled) "开" else "关"}" +
                (if (changed) "（下一帧生效）" else "（本来就是）") +
                " · ${foveationSettings.gazeHalfAngleLabel()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `render gaze <半角>` 的执行：改注视区半角（度）。
     *
     * @param degrees 目标半角（未吸附，`FoveationSettings` 会吸附到 0.5° 网格并钳制）
     */
    private fun setGazeHalfAngleLine(degrees: Float): String {
        val changed = foveationSettings.setGazeHalfAngleDeg(degrees)
        val result =
            "注视区半角 · ${foveationSettings.gazeHalfAngleLabel()}" +
                (if (changed) "（下一帧生效）" else "（值没变，可能被吸附/钳制）")
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `render tiers on` / `render tiers off` 的执行：切**渲染分级**的迁移开关（评审 R18）。
     *
     * `off` 之后本泵输出空表、`isArrivalReady` 回答 `null`，调用方完整退回
     * "按角径单一判定"的旧实现 —— 这是"新判据出问题时能一键排除嫌疑"的唯一开关。
     *
     * @param enabled `true` = 新分级生效
     * @return 一行结果（面板显示 + 日志）
     */
    private fun setRenderTiersLine(enabled: Boolean): String {
        renderTierPump.mode = if (enabled) RenderTierPump.Mode.AUTO else RenderTierPump.Mode.OFF
        // 关闭时立刻清掉渲染侧的计划：否则会停在"上一帧的层级"直到下一次成功喂泵
        // （窗外没天体 / 眼位不可信时不会喂）。这是 `off` 必须能**完整**退回旧判据的一部分。
        if (!enabled) space?.renderTierPlan = emptyMap()
        val result =
            if (enabled) {
                "渲染分级 · 开（七档 POINT…WORLD + 分级装载）· ${renderTierPump.describe()}"
            } else {
                "渲染分级 · 关（退回按角径单一判定，`render tier` 仍管窗口活跃度档）"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * `virtual on|off` 的执行：拨「开启虚拟天体」，并回报这次切换对**停靠层级**的影响。
     *
     * 写的是 [universeDataSettings]（与平板设置页同一条写路径，会落进偏好文件）；
     * 切换只影响**下一段**锁定 / 跃迁 —— 已经停靠的位置不变，这与产品口径一致，
     * 所以回执里必须说明"要重新锁一次才生效"，否则会误判成"拨了没用"。
     *
     * @param enabled `true` / `false` = 写入；`null` = 只读
     */
    private fun setVirtualBodiesLine(enabled: Boolean?): String {
        val changed = if (enabled == null) false else universeDataSettings.setVirtualBodiesEnabled(enabled)
        val on = universeDataSettings.virtualBodiesEnabled
        val level =
            if (on) {
                "团 / 星系一定展开成员，抵达是航点"
            } else {
                "只到有真实数据的层级，可能停在团 / 星系本身（60° 停靠构图）"
            }
        val result =
            "虚拟天体 · ${if (on) "开" else "关"}（$level）" +
                when {
                    enabled == null -> " · 只读"
                    changed -> " · 已写入，下一段锁定 / 跃迁生效"
                    else -> " · 本来就是"
                }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 强制抓住标定物（`nav anchor grab`，**调试用**）。
     *
     * ## 为什么要强制
     *
     * 模拟器的右手柄是静态占位位姿（KB C37），指着 20 cm 的模型这件事在模拟器上
     * 本来做不到。这里跳过"指着才抓"的判据直接进入拖动会话，之后用
     * `hud ray <方位> <仰角>` 注入新指向，逐帧看模型是否跟着平移 + 旋转。
     *
     * 顺手松开 HUD 中央球：同一颗握持键不能同时拖两颗球。
     */
    private fun grabNavAnchor(): String {
        // 与 [updateNavSphere] 同一套门控：调试指令**不许绕过**它 ——
        // 绕过就等于把"飞行中抓不住"这条需求验不到了。
        val state = flight?.state?.value
        if (state != null && !state.isStationary()) {
            val result =
                "NAV: 飞船没停稳（速度 ${state.velocity.magnitude().round2()} km/s），" +
                    "飞行中不能抓握标定物"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        if (!navSphereSettings.anchorVisible) {
            val result = "NAV: 标定物已隐藏（先 `nav anchor show`），隐藏时不可抓"
            Log.i(TAG_EDITOR_HOST, result)
            return result
        }
        val pose =
            ShipAnchorPose(
                positionM = navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose()),
                // 模型朝向是**它自己的**标定值，不读飞行姿态（见 [navAnchorAttitude]）
                attitude = navAnchorAttitude,
            )
        val ray =
            controllerRayOf()?.let { AnchorRay(originM = it.originM, direction = it.direction) }
                ?: return "NAV: 没有可用的指向射线（`hud pointer gaze` 会挡掉手柄，先 `hud pointer auto`）"
        hudHubGrab.release()
        val begun = navAnchorDrag.forceBegin(ray, pose)
        navAnchorGripOverride = begun
        val result =
            if (begun) {
                "NAV 已抓住标定物（接着发 `hud ray <方位> <仰角>` 移动 / 旋转它，`nav anchor release` 结束）"
            } else {
                "NAV: 射线方向退化，抓不住"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /** 松开标定物（`nav anchor release`）：清调试握持覆盖 + 结束拖动会话。 */
    private fun releaseNavAnchor(): String {
        val wasGrabbed = navAnchorDrag.grabbed
        navAnchorGripOverride = false
        navAnchorDrag.release()
        val result = "NAV ${if (wasGrabbed) "已松开" else "本来就没抓着"}标定物 · ${navStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 临时改整组仰角偏移（`hud elevation <度>`，**调试用**）。
     *
     * 产品值恒为 0；模拟器的头姿是静止的（俯角约 7°），靠它才能把某一排拉进视线里验证命中。
     *
     * @param degrees 仰角偏移（度，正 = 整组抬高）；超界钳到 ±60°
     */
    private fun setHudElevation(degrees: Float): String {
        hudDeckElevationOffsetDegrees =
            degrees.coerceIn(HudPanelSpec.ELEVATION_MIN_DEGREES, HudPanelSpec.ELEVATION_MAX_DEGREES)
        val result = "HUD 仰角偏移=${"%.0f".format(hudDeckElevationOffsetDegrees)}° · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 选"谁在指"（`hud pointer auto|gaze|controller`，**调试用**）。
     *
     * 产品恒为 AUTO（有手柄射线用手柄、没有用注视）。切到 GAZE 是为了在模拟器上验注视链路：
     * 模拟器会给右手柄一个静态占位位姿，AUTO 下它会一直命中右下那块面板。
     *
     * @param source 来源
     */
    private fun setHudPointerSource(source: HudPointerSource): String {
        hudPointerSource = source
        hudHubGrab.reset()
        val result =
            "HUD 指向来源=${source.name.lowercase()} · ${hudStatusLine()}"
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 注入 / 关闭一条假的手柄射线（`hud ray`，**调试用**）。
     *
     * 模拟器的右手柄位姿是静态占位（KB C37），"指着图标 / 某块面板"在模拟器上无法用手完成；
     * 这条指令把输入层换成一条任意方向的射线，验的是命中与展开的真链路。
     *
     * @param azimuthDegrees 方位角（度）；`null` = 关闭注入，回到真实手柄射线
     * @param elevationDegrees 仰角（度）
     */
    private fun setHudRay(azimuthDegrees: Float?, elevationDegrees: Float?): String {
        hudDebugRayAzimuthDegrees = azimuthDegrees
        hudDebugRayElevationDegrees = elevationDegrees ?: 0f
        hudHubGrab.reset()
        val result =
            if (azimuthDegrees == null) {
                "HUD 手柄射线注入=关 · ${hudStatusLine()}"
            } else {
                "HUD 手柄射线注入=方位 ${"%.0f".format(azimuthDegrees)}° / " +
                    "仰角 ${"%.0f".format(hudDebugRayElevationDegrees)}° · ${hudStatusLine()}"
            }
        Log.i(TAG_EDITOR_HOST, result)
        return result
    }

    /**
     * 一行 HUD 状态（`hud status`）。
     *
     * 模拟器截图拿不到空间层（KB C20），所以"四块面板有没有画、内容是什么、指向命中了没有"
     * 必须有一条**不依赖截图**的证据：四块各自的贴图尺寸与内容、本帧指向命中、整组方位、
     * 球是否被抓、自动收起的进度都打出来。
     */
    private fun hudStatusLine(): String =
        buildString {
            append("面板=")
            append(
                when {
                    hudPanelHidden -> "隐藏"
                    hudPanelExpanded -> "展开"
                    else -> "收起（仅门框）"
                },
            )
            append(" 实体=")
            append("${hudPanels.size}/4")
            append(" 开合=")
            append(describeHudPortal())
            append(" 球=")
            append(if (hudHub != null) "已挂" else "未挂")
            append(" 图标=")
            append(if (hudIcon != null) "已挂" else "未挂")
            append(" 光标=")
            append(
                when {
                    hudCursor == null -> "未挂"
                    hudCursor?.visible != true -> "隐藏"
                    // 距离 + 命中标志直接说明"贴在哪"：0.95 m 命中 ≈ 图标/球，1.15 m 落空 = 兜底位置
                    hudCursorDistanceM == null -> "显示"
                    else ->
                        "显示(%.2f m %s)".format(
                            hudCursorDistanceM,
                            if (hudCursorOnTarget) "命中" else "落空",
                        )
                },
            )
            append(" 整组方位=")
            append("%.0f".format(hudDeckAzimuthDegrees))
            append("° 仰角偏移=")
            append("%.0f".format(hudDeckElevationOffsetDegrees))
            append("° 头视=")
            append(describeViewerDirection())
            append(" 指向=")
            append(
                when {
                    hudPointerSource == HudPointerSource.GAZE -> "注视（强制）"
                    hudDebugRayAzimuthDegrees != null -> "手柄（注入）"
                    hudPointerFromController -> "手柄"
                    hudPointerSource == HudPointerSource.CONTROLLER -> "无（强制手柄但没位姿）"
                    else -> "注视"
                },
            )
            // 指针角度必须与 `头视=` 并排：整组方位由**指针**驱动 1:1，
            // 只有这两个角一起看才知道"面板为什么跑到那边去了"
            append(" 指针方位=")
            append("%.0f".format(hudPointerAzimuthDegreesLast))
            append("°/仰角 ")
            append("%.0f".format(hudPointerElevationDegreesLast))
            append("°")
            append(" 命中=")
            append(describeHudHit(hudGazeHit))
            append(" 落点=")
            append(hudGazePoint?.let { "%.2f,%.2f".format(it.u, it.v) } ?: "—")
            append(" 抓球=")
            append(if (hudHubGrab.grabbed) "抓住" else "未抓")
            // 握持能力的可见性：模拟器从不派发握持事件，必须能从读数区分"松开"与"没有这个输入"
            append(
                when {
                    !hudControllerRay.gripSignalSeen() -> "（握持=无输入）"
                    hudControllerRay.gripHeld() -> "（握持=按住）"
                    else -> "（握持=松开）"
                },
            )
            append(" 自动收起=")
            append("${hudExpiredSlots.size}/4")
            HudPanelSlot.entries.forEach { slot ->
                append(" [")
                append(slot.displayName)
                append(":")
                append(hudPanels[slot]?.textureSize ?: "无贴图")
                append(" ")
                append(hudContents[slot]?.readout() ?: "无内容")
                append("]")
            }
        }

    /**
     * 开合表现 → 一行判读文本（`开合=0.42 收起中 竖线亮`）。
     *
     * 模拟器截图拿不到空间层（KB C20），"面板到底滑到哪了、竖线是亮是灰"只能靠读数：
     * `reveal` 是面板露出比例（0 = 完全没入竖线），`phase` 是这一帧的阶段。
     *
     * @return 形如 `0.42 收起中 竖线亮` 的短文本
     */
    private fun describeHudPortal(): String {
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        val phase =
            when (hudPortal.phase) {
                HudPortalPhase.SHOWN -> "展开"
                HudPortalPhase.COLLAPSING -> "收起中"
                HudPortalPhase.HIDDEN -> "收起"
                HudPortalPhase.EXPANDING -> "伸出中"
            }
        val line = if (hudPortal.lineBrightness(nowSeconds) >= 0.999f) "竖线亮" else "竖线灰"
        return "%.2f %s %s".format(hudPortal.revealFraction(nowSeconds), phase, line)
    }

    /**
     * 当前头朝向的方位 / 仰角（度，与本项目的面板方位约定一致：0 = Stage 正前方，正 = 右）。
     *
     * 为什么要打进 `hud status`：注视链路只在"视线方向 ≈ 面板方向"时才可能命中，
     * 而面板方向就是 `方位=` / `仰角=` 这两个数。两个数一比就知道差多少度 ——
     * 模拟器上判"注视不命中"到底是因为没看那边，还是因为几何算错，全靠这一行。
     *
     * @return `方位 12° / 仰角 -3°` 形式的短文本
     */
    private fun describeViewerDirection(): String {
        val forward = currentViewerPose().forward.normalized()
        if (forward == Vec3.ZERO) return "—"
        val azimuthDegrees =
            Math.toDegrees(
                atan2(
                    Vec3.dot(forward, Vec3.RIGHT).toDouble(),
                    Vec3.dot(forward, Vec3.FORWARD).toDouble(),
                ),
            ).toFloat()
        val elevationDegrees = Math.toDegrees(asin(forward.y.toDouble())).toFloat()
        return "方位 %.0f° / 仰角 %.0f°".format(azimuthDegrees, elevationDegrees)
    }

    /**
     * 指向命中 → 一行短描述（日志用）。
     *
     * @param hit 本帧命中；`null` = 没指着面板
     */
    private fun describeHudHit(hit: HudDeckHit?): String =
        when (hit) {
            null -> "无"
            HudDeckHit.Hub -> "中央球"
            HudDeckHit.Icon -> "收起图标"
            is HudDeckHit.CollapsedPanel -> "${hit.slot.displayName} 空位（收起态）"
            is HudDeckHit.Panel -> "${hit.slot.displayName} 行=${hudDeckLineLabelAtOrNull(hit) ?: "空白"}"
        }

    /**
     * 命中点落在哪一行（标签），判读用。
     *
     * @param hit 面板命中
     * @return 行标签；落在标题区 / 空白处返回 `null`
     */
    private fun hudDeckLineLabelAtOrNull(hit: HudDeckHit.Panel): String? {
        val content = hudContents[hit.slot] ?: return null
        return hudDeckLineLabelAt(content, hit.point)
    }

    /**
     * 推进一帧飞行（由 `UniverseStage` 的帧循环调用）。
     *
     * ## 为什么是"推"而不是"拉"
     *
     * 帧时钟只有表现层拿得到（`withFrameNanos`）。飞行模块不自己起定时器，
     * 避免出现两个时钟（一个按 vsync、一个按延时）互相打拍子。
     *
     * HUD 每 [HUD_REFRESH_INTERVAL_NANOS] 才重算一次：`StateFlow` + Compose 每秒
     * 重组 60 次会让面板文字抖动，而人眼对 10 Hz 的读数完全够用。
     *
     * @param deltaSeconds 距上一帧的秒数；传 0 表示"只刷新 HUD"（用于首帧）
     */
    fun advanceFlight(deltaSeconds: Float) {
        // 本帧起点：后面几处"可延后的重活"（补天空层 / 星尘重烘）用它判断要不要让到下一帧
        val frameStartNanos = System.nanoTime()
        // 调试指令必须先执行：它们改的是"这一帧的起始条件"（船位 / 姿态 / 档位），
        // 排在飞行推进之后会让摆位晚一帧，日志里的船位与窗内画面就对不上
        drainDebugCommands()
        // 分帧建窗（BUG-0049 修法 A）：`scene.sync` 只排队，这里每帧按预算建一扇。
        // 必须排在活跃度判定之前：新建的窗这一帧就能被判档，不会"先关一帧再开"。
        val builtPortholes = perfTrace("ST/portholeBuild") { scene?.pumpPendingBuilds() } ?: 0
        // 分级渲染设置 → 场景（只在值变化时灌一次）。必须在活跃度判定之前：
        // 同一帧改的半角要在这一帧的判档里生效，否则平板读数与画面差一帧
        applyGazePartitionIfNeeded()
        // 分帧补共用天空层（Phase 1.5）：星点 / 晕圈 / 深空三份网格一次建一份，
        // 把"第 1 扇窗剩余 ~1.2 s"摊到三帧。排在建窗之后：先让窗出现（缺层的窗也有银河带）。
        //
        // **与建窗互斥（启动期错峰）**：首帧队列里可能排着 6–8 扇窗，每扇 ~1 s，
        // 而一层深空网格单独就要 1–2 s。两个重活同帧做会逼近 WindowManager 的 5 s
        // 输入分发超时（BUG-0049 残余）。
        //
        // 再加一道**本帧预算**：这一帧到此刻已经花掉超过 [STARTUP_HEAVY_BUDGET_MS]
        // 就整段跳过（冷启动第 2–3 帧各有一份 1–2 s 的首次开销，单靠"与建窗互斥"
        // 挡不住它们后面的第二块重活）。稳态下这段判断的 elapsed 通常 < 30 ms，
        // 不会影响正常补层。
        val frameElapsedMs = (System.nanoTime() - frameStartNanos) / NANOS_PER_MILLISECOND
        if (builtPortholes == 0 && frameElapsedMs < STARTUP_HEAVY_BUDGET_MS) {
            perfTrace("ST/skyLayers") { space?.pumpSkyLayers() }
        }
        // 活跃度分级（ADR-0017）：按**注视方向**给每扇窗判 A/B/C 档，C 档关 Portal、换玻璃。
        // 必须排在 followEye **之前**：先把窗判成休眠，这一帧就不写天球跟眼；
        // 反过来会让被休眠的窗先跟一次眼，省下的 ECS 写又白花回去。
        //
        // 判定用的是**平滑后的**注视方向（`GazeDirectionSmoother`，τ = 200 ms）：
        // 拿原始头朝向直接判，窗会在阈值上每帧翻转，整片内容跟着闪（ADR-0017 §3.3）。
        //
        // 眼位 / 前向取**同一次**采样，并带上"是否可信"：分两次读可能拿到不同帧的数据，
        // 而且"这次用了兜底眼位"只有采样处知道（BUG-0054）。
        val activityPose = activityPoseSample()
        // 眼位不可信时**不喂**平滑器：兜底前向（−Z）会把平滑历史带歪，恢复可信后要拖 200 ms
        // 才收敛；判档本身也会被 `eyeTrusted = false` 拦掉。
        val gazeForward =
            if (activityPose.trusted) {
                gazeSmoother.update(activityPose.forward, deltaSeconds)
            } else {
                gazeSmoother.reset()
                activityPose.forward
            }
        // 判档时钟只取一次：世界级降档的停留计时必须与逐窗判档用**同一个**时刻，
        // 否则"这一帧刚出现 A 档窗"与"已经持续 1 s 没有 A 档窗"会自相矛盾
        val activityClockSeconds = System.nanoTime() * NANOS_TO_SECONDS
        val windowActivity =
            perfTrace("ST/windowCull") {
                scene?.cullInactiveWindows(
                    eyeM = activityPose.eyeM,
                    gazeForward = gazeForward,
                    eyeTrusted = activityPose.trusted,
                    nowSeconds = activityClockSeconds,
                )
            }
        // 把结论分发给宇宙层（休眠窗不跟眼、不摆星尘）。星尘重烘在下面由同一份标记喂给 `StarDustRig`。
        space?.setDormantWindows(windowActivity?.dormantWindowIds ?: emptySet())
        space?.setPeripheralWindows(windowActivity?.peripheralWindowIds ?: emptySet())
        // 世界级内容档（ADR-0017 §6.5）：星点 / 晕圈是**一份实体**、被所有窗共用，
        // 所以只能按"本帧有没有任何一扇窗在注视区"整层切（规则见 `WorldContentTierGate`）。
        // 必须在 `cullInactiveWindows` 之后：它要的是同一帧刚判出来的档位。
        perfTrace("ST/worldContentTier") {
            val worldTier =
                worldContentTierGate.update(
                    gazeWindowCount = windowActivity?.gazeCount ?: 0,
                    peripheralWindowCount = windowActivity?.peripheralWindowIds?.size ?: 0,
                    nowSeconds = activityClockSeconds,
                )
            space?.setWorldContentTier(worldTier)
        }
        // 天球跟眼：**必须排在所有飞行逻辑之前**，而且不能因为"还没进入飞行"就跳过 ——
        // 球心一旦落后于眼睛，窗外就可能是球的外表面（翻转），那是几何错误，不只是观感
        perfTrace("ST/followEye") { space?.followEye(currentEyePositionM()) }
        // 舱内传送门圆盘（`design/egress.md` §3）：摆在房间地板上，按可用性换外观。
        // 排在 followEye 之后是因为它要用**这一帧**的眼位做站立判定；
        // 排在飞行推进之前是为了"回舱第一帧就能看到门"，而不是等会话建好。
        perfTrace("ST/cabinPortal") { advanceEgressPortal() }
        // 背景切换的闪光壳：同样不能因为"还没进入飞行"就跳过 —— 画质切换可能在
        // 飞行会话建好之前就发起，那一次的抬盖/揭盖也必须走完，否则壳会卡在盖满状态
        perfTrace("ST/skyBackdrop") { advanceSkyBackdrop(deltaSeconds) }
        // 舷窗背面：按眼位判侧必须**在飞行会话存在之前就开始跑**。
        // 上一版把它放在 `flight ?: return` 之后，于是"还没抵达 / 还没进入飞行"时
        // 判侧从不执行 —— 玩家在房间里看贴墙舷窗的背面（Portal 背面黑片）时，
        // 换侧那一步永远不会发生（BUG-0024 复现的直接原因之一）。
        perfTrace("ST/portholeFaceSide") { scene?.updateFaceSide(currentEyePositionM()) }
        val session = flight ?: return
        // 平板请求可能比头姿 / 背板先到：每帧补试一次，拿到就落地（正常情况下直接返回）
        retryTabletRefresh()
        // 存档里的锁定若是星表目标，重建时星表往往还没解析完：星表一到就补锁（见下）。
        retryPendingLockRestore(session, deltaSeconds)
        // 姿态所有权：地表接近 / 起飞 / 停靠期间由 `SurfaceApproach` 通过 `setAxis` 独占，
        // 自动朝向本帧必须停手（否则两边争同一个自由度，船头会在两个目标之间抖）。
        session.setExternalAttitudeOwnership(surfaceApproach.phase != SurfacePhase.IDLE)
        if (DEBUG_SKY_BACKDROP_DEMO) runSkyBackdropDemo(deltaSeconds)
        // 虚空档演示：只是**显示**验证，不改层级、不改飞行状态
        if (DEBUG_VOID_SKY_DEMO) runVoidSkyDemo()
        if (DEBUG_HMD_TRACKING_LOG) logHmdTracking(deltaSeconds)
        if (DEBUG_FLIGHT_AUTOPILOT) {
            autopilotElapsedSeconds += deltaSeconds
            applyAutopilot(autopilotElapsedSeconds)
        }
        // 档位钻取必须排在 advanceBy **之前**：杆位是这一帧状态机的输入，
        // 摆晚了就只能在下一帧生效，时间表与日志会错开一帧
        if (drillEnabled) {
            tierDrillElapsedSeconds += deltaSeconds * TIER_DRILL_TIME_SCALE
            applyTierDrill(tierDrillElapsedSeconds)
        }
        val state =
            if (deltaSeconds > 0f) {
                perfTrace("ST/advanceSession") { advanceSession(session, deltaSeconds) }
            } else {
                session.state.value
            }

        // 跃迁档没有"贴地"这回事：档位一进入跃迁，立刻撤掉 T2 / T3 的一切画面所有权。
        // 这是所有"离开地表 / 飞出星系 / 中途升档"路径的统一出口之一（BUG-0127）：
        // 以前只有 `advanceSurfaceShellBand` 的半角判据会撤，而 `SYSTEM-DETACH` 那一帧
        // 提前 return、`gravity == null` 那一支也没撤 —— 36 块地形留在窗心跟着舱室飞。
        if (session.tier().isJump) {
            dropSurfaceOwnership("跃迁档=${session.tier().titleZh}")
        } else if (session.location.systemId == null) {
            // 不在任何行星系内（深空 / 星系之间）：`advanceSystemCruise` 的第一行就会 return，
            // 永远走不到半角判据 —— 那是"贴地所有权没有出口"的结构缺口（BUG-0127 §9）。
            // 放在这里而不是 `advanceSurfaceShellBand` 里：本行**无条件每帧执行**，不会被提前 return 绕过。
            dropSurfaceOwnership("不在行星系内")
        }
        // 表面世界拆场倒计时（2026-11-25）：出带只排队，确认 2 s 仍在带外才真拆。
        // 推进点放在这里而不是 `clear()` 里：跃迁 / 系内超巡 / 原地不动都要能走到。
        advanceSurfaceWorldTeardown(deltaSeconds.toDouble())

        // ---- 抵达前预加载：落点行星系的天体先装好，倒计时才允许开始 ----
        // 必须在 handleWarpExit 之前：同一帧里"先装天体、再处理抵达"顺序才对，
        // 反过来的话第一次抵达会因为门没开而被推迟一帧（表现为到站晚一帧）
        perfTrace("ST/preloadBodies") { preloadArrivalBodies(session) }
        traceLegPacing(session)

        // ---- 抵达行星系：生成系统 + 把主星与行星挂到窗外 ----
        // 必须在 buildFlightTelemetry 之前：本帧的"已抵达"小节要读到刚生成的系统
        perfTrace("ST/handleWarpExit") { handleWarpExit(session) }

        // ---- 星系离别（需求 1b）：层级从"某星系内"掉到"虚空" → 模型退远、缩成一颗像素 ----
        // 必须排在 handleWarpExit 之后：那一帧先把窗外切成虚空档，离别模型才有黑底可站
        // 边界判定排在离别**之前**：同一帧里"判到飞出盘外 → 清层级 → 触发离别"
        perfTrace("ST/galaxyBoundary") { advanceGalaxyBoundary(session) }
        perfTrace("ST/galaxyDeparture") { advanceGalaxyDeparture(session, deltaSeconds) }

        // ---- 行星系超巡区间的尺度定标：按本系直径重算（`SystemCruiseBand`）----
        // 必须排在 `handleWarpExit` 之后（抵达那一帧才有新系统）、`buildFlightTelemetry` 之前
        // （本帧的"本档上限"要读新值）。
        updateSupercruiseBand(cruiseSystem)

        // ---- 系内超巡：语义位移 → 窗外角位置 / 半角 / 轨道环 ----
        if (deltaSeconds > 0f) {
            perfTrace("ST/systemCruise") { advanceSystemCruise(session, state, deltaSeconds) }
        }

        // ---- 跃迁天空交接（方案 A）：途中 impostor + 窗口期提交程序化天 ----
        // 必须在抵达处理之后、pending 换底之前：窗口开的那一帧先标好 applied 剖面
        perfTrace("ST/warpSkyHandoff") { advanceWarpSkyHandoff(session) }

        // ---- 停靠演出（第 5b 步）：团 = 60° 构图，星系 = 模型按角径反算距离常驻 ----
        // 必须排在 `advanceWarpSkyHandoff` 之后：那里在"窗口关了"时会 `clearVisible()`，
        // 停靠保持要在同一帧把它重新摆好，否则模型每帧被隐藏一次（表现为闪）。
        perfTrace("ST/structureDock") {
            advanceStructureDock(deltaSeconds)
            advanceStructureApproachGate(session)
        }

        // ---- 天球跟随（方案 §3）：星系内位移 → 银河带偏航 + 按桶重烘 ----
        // 排在交接之后：交接可能刚把剖面切成程序化档，跟随要在同一帧就能接手
        perfTrace("ST/skyFollow") { advanceSkyFollow(session) }

        // ---- 跃迁疾驰档（R1–R4）：tier ≥ JUMP_SECTOR 的巡航段熄天球、拉光束、压色层 ----
        // 排在跟随之后：疾驰档一进来就要把跟随停掉，晚一帧就会多排一张没用的烘焙
        perfTrace("ST/warpShear") { advanceWarpShear(session, deltaSeconds) }

        // ---- 程序化天图（阶段 D）：跃迁途中预烘，就绪后在盖满那一帧换底 ----
        // 预烘必须每帧都试：目标一旦锁定就知道要去哪个星系，不必等到抵达才开始烘
        perfTrace("ST/proceduralSky") {
            if (DEBUG_PROCEDURAL_SKY_DEMO) runProceduralSkyDemo()
            prefetchProceduralSky(session)
            applyPendingProceduralSky()
            dumpRequestedSkyIfReady()
        }

        // ---- 抵达逼近（阶段 E）：演示开关下把窗外的调试恒星重走一遍抵近 ----
        if (DEBUG_APPROACH_DEMO) perfTrace("ST/approachDemo") { runApproachDemo(deltaSeconds) }

        // ---- 座舱抖动：先判"这一帧发生了什么"，再推进波形，最后一次性写给天球与星尘 ----
        // 顺序不能反：抖动必须按**本帧事件**触发，否则会晚一帧，视觉上像"换完档才震"。
        val shakeOffset =
            perfTrace("ST/updateShake") {
                updateShake(deltaSeconds, session, state)
                cockpitShake.offset
            }
        // `skyRig.apply` 内部会先过一遍 `PortholeSpace.maintainSkyLayers()`（按 0.5 s 节流）
        // 再在姿态没变时提前返回，所以它是"多数帧很便宜、偶发帧很贵"的那一类，
        // 单独一个切片才能在 Perfetto 上把这两种帧分开。
        perfTrace("ST/skyOrientation") { skyRig?.apply(state, shakeOffset) }
        // 星体的自转与日珥脉动：`skyRig.apply` 在姿态不变时会提前返回，
        // 所以动画必须走**独立入口**，否则"站着不动"时恒星就是一张静止的图。
        // 注意：本函数每帧被调，但真正写 ECS 已按 12 Hz 节流（`StarAnimationCadence`）。
        if (deltaSeconds > 0f) {
            perfTrace("ST/starAnimation") {
                starAnimationSeconds += deltaSeconds
                space?.updateStarAnimation(starAnimationSeconds, deltaSeconds)
            }
        }
        // 星尘（P1）：一份 Stage 场按飞船位姿算宇宙反向相对运动；每窗只裁剪 + 烘网格。
        //
        // 网格重建时机（负责人 2026-11-05）：
        // 1) 舷窗吸附到墙（可倾斜）→ 按当时 Δ + 窗面位姿生成；
        // 2) 玩家改飞船↔房间相对位姿 Δ → 全部吸附窗标脏排队重烘；
        // 3) 常规 40 Hz 轮转（每帧最多一扇，KB §7.4.1）。
        // `StarDustRig.advance` 内自动检测 Δ / 窗位姿变化并标脏。
        if (deltaSeconds > 0f) {
            val dust = starDustRig
            if (dust != null) {
                val anchor =
                    navAnchorPositionM ?: defaultNavAnchorPosition(currentViewerPose()).also {
                        navAnchorPositionM = it
                    }
                val shipFrame = state.modelAttitude
                dustNoseStageDirection = shipFrame.rotate(Vec3.FORWARD)

                val windows = space?.starDustWindowFrames() ?: emptyList()
                val angularBody = state.angularVelocityInBody()
                dust.advance(
                    deltaSeconds = deltaSeconds,
                    velocityBodyKmPerSecond = state.velocityInBodyKmPerSecond(),
                    angularBodyRadPerSecond = angularBody,
                    shipFrame = shipFrame,
                    eyeStageM = currentEyePositionM(),
                    anchorStageM = anchor,
                    windows = windows,
                    // 长度按**速度档**分级（亚光速最长 0.30 m，每升一档 +0.30 m），
                    // 档内再按速度调整各长度档出现概率（见 `StarDustLengthTable`）。
                    // 疾驰档（tier ≥ JUMP_SECTOR 且逼近相位不是 PERFORMANCE）改用"光束表"：
                    // 那一段窗外没有天球，光束是唯一内容，长度直接拉到能穿过整个窗
                    tier = session.tier(),
                    shear = warpShearActive,
                    // 休眠窗（视锥 + R 度外）不参与 40 Hz 轮转重烘；唤醒帧强制补一份
                    dormantWindowFlags = space?.dormantWindowFlags() ?: emptyList(),
                    // 外周窗（B 档）重烘降到 10 Hz：窗还看得见，但不需要 40 Hz 的条纹相位
                    peripheralWindowFlags = space?.peripheralWindowFlags() ?: emptyList(),
                )
                // 残转轴取证必须在 takeBake **之前**：bake 会把该窗残余计时清零
                if (DEBUG_STAR_DUST_LOG) {
                    logStarDustState(
                        dust = dust,
                        windows = windows,
                        shipFrame = shipFrame,
                        angularBodyRadPerSecond = angularBody,
                        deltaSeconds = deltaSeconds,
                    )
                }
                // 每帧最多重烘一扇窗（含 Δ 变化触发的脏窗队列）。
                // `ST/starDustBake` 单独切片：里面有一次 `replaceWithMeshModel`（均值 2.74 ms、
                // 最坏 12 ms），只有把它从 `ST/*` 里分出来才知道"这一帧贵在烘焙还是别处"（Phase 0 打点）。
                //
                // 启动期让路：这一帧前面已经花掉超过 [STARTUP_HEAVY_BUDGET_MS] 就不烘 ——
                // 首份网格在模拟器上 ~1 s，与建窗 / 首次巡航叠加就是 5 s 的那一帧。
                // `takeBake` 的脏窗队列会保留，下一帧照烘，只是晚一帧上屏。
                val dustElapsedMs = (System.nanoTime() - frameStartNanos) / NANOS_PER_MILLISECOND
                if (dustElapsedMs < STARTUP_HEAVY_BUDGET_MS) {
                    perfTrace("ST/starDustBake") {
                        // 两段分开计价：`takeBake` 是纯 Kotlin 的场计算（可缓存 / 可降频），
                        // `updateStarDust` 里有一次 `replaceWithMeshModel`（按顶点线性，只能主线程）。
                        // 47 ms 到底是哪一半，不拆开就只能猜（BUG-0065 §12 的教训）。
                        val baked = perfTrace("ST/starDustField") { dust.takeBake() }
                        if (baked != null) {
                            val (index, streaks) = baked
                            perfTrace("ST/starDustSwap") { space?.updateStarDust(index, streaks) }
                            dustMeshUpdateCount++
                        }
                    }
                }
                // 窗刚吸附、还没有几何时立刻按当前 Δ 补一份
                windows.indices.forEach { index ->
                    if (space?.hasStarDustGeometry(index) == false) {
                        dust.streaksOf(index)?.let { space?.updateStarDust(index, it) }
                    }
                }
                // **必须在 takeBake / streaksOf 之后**再取残余：这两个函数会把该窗计时清零，
                // 先取会导致烘完那一帧多叠一次残余（整层跳 0.9 m / 5.7°，即"一顿一顿"）。
                space?.applyDustField(dust.framesNow())
            }
        }

        val now = System.nanoTime()
        if (lastTelemetryNanos == 0L || now - lastTelemetryNanos >= HUD_REFRESH_INTERVAL_NANOS) {
            lastTelemetryNanos = now
            telemetry =
                buildFlightTelemetry(
                    state = state,
                    targetFinder = targetFinder,
                    throttleLeverPosition = session.throttleLever(),
                    tier = session.tier(),
                    warp = session.warp,
                    location = session.location,
                    overdriveHoldFraction = session.overdriveHoldFraction(),
                    arrivedSystem = arrivedSystem,
                    arrivalHeadline = arrivalHeadline,
                    locationChain = buildLocationChain(session.location),
                    // 船头朝向的可锁定候选（只读）+ 按钮可用性：导航球不再自动锁定，
                    // 这一行是平板"锁定"按钮的唯一依据（见 FlightSession.lockHeadingCandidate）
                    headingCandidate = session.headingCandidate,
                    canLockHeadingCandidate = session.canLockHeadingCandidate,
                    dockedStructure = dockedStructureTargetOf(session),
                    // 本档上限按当前行星系定标（小系里远低于 200c，见 `SystemCruiseBand`）
                    supercruiseBand = session.supercruiseBand(),
                )
            // 降落评估（按钮可用性 / 全息盘颜色 / 状态一句话都在里面）。
            // 不放进 `buildFlightTelemetry`：`navigation` 不该依赖 `landing`（2026-11-21）
            landingReadout = currentLandingReadout()
        }
        if (DEBUG_FLIGHT_INPUT_LOG) logFlightInput(session, state, deltaSeconds)
        // HUD 放在遥测之后：面板读的就是本帧刚生成的 `telemetry`，
        // 与驾驶台读数不可能出现"两份数字"（§5.2 的 ①② 两区共用同一份格式化结果）
        // 导航球排在 HUD **之前**：它先处理标定物抓握，抓握期间 HUD 要让出握持键
        // （同一颗握持键不能同时拖两颗球）
        // 全息星图：每帧喂"飞船在世界里的位置 + 是否在跃迁途中"，标记据此换材质。
        // 必须排在 `handleWarpExit` / 系内超巡之后：抵达那一帧 `location` 才刚更新，
        // 排前面标记会晚一帧落到新星系。
        // 渲染分级（方案 §10 第 6 步）排在星图之前：它要读本帧刚更新完的天体表
        // （`arrivedBodies`），而它的输出只影响下一帧的建件选择，不阻塞本帧任何逻辑。
        perfTrace("ST/renderTiers") {
            advanceRenderTiers(session, state, gazeForward, activityPose.trusted, deltaSeconds)
        }
        perfTrace("ST/starMap") { advanceStarMap(session) }
        perfTrace("ST/updateNavSphere") { updateNavSphere(session, state) }
        perfTrace("ST/updateHud") { updateHud(session, state, deltaSeconds) }
        // 存档（P1-A7）：层级变化当场写、其余 3 s 一次。必须排在 `handleWarpExit` 之后
        // （那一帧 `location` 才是新层级），且排在 HUD 之后（不占人眼可见的更新路径）。
        perfTrace("ST/flightSave") { persistFlightIfDue(session, deltaSeconds) }
        // 舷窗布置落盘（P3-C1）：变更后 1 s 内写一次。排在存档之后 —— 两者都是低优先级 IO，
        // 但布置变更更稀疏，先保证飞行存档的时序不受影响。
        perfTrace("ST/portholeSave") { persistPortholesIfDue(deltaSeconds) }
        logTierTransition(session)
        logWarpState(session, deltaSeconds)
        // 全流程看门狗：某段停留超过正常上限时写一行 `FLOW … step=STALL`
        tickFlowWatchdog()
    }

    /**
     * 把"所在层级"拼成驾驶台顶部那四级链条（星系团 / 星系 / 行星系 / 星体）。
     *
     * 名字一律从当前检索器反查（`WarpTargeting.targetById`）：`WarpLocation` 只存 id，
     * 名字表在检索器那边。查不到时那一级显示 `-`，**不要**退回 id ——
     * 玩家看到的应该是一个不认识的名字，而不是一串 A1656-G3-S3 这样的内部标识。
     *
     * **唯一的例外是 [HomeGalaxy]**：开局就"在银河系内"，而银河系不在跃迁目标表里
     * （它就是我们所在的那一个），走星表反查会得到 `-`。那一格恰恰是开局唯一有值的格子，
     * 显示 `-` 等于告诉玩家"你不知道自己在哪"，所以由 [HomeGalaxy.nameOf] 兜住。
     *
     * @param location 飞船所在层级（来自飞行会话，只读）
     */
    private fun buildLocationChain(location: WarpLocation): LocationChain =
        locationChainOf(
            location = location,
            nameOf = { id -> warpTargeting?.targetById(id)?.name ?: HomeGalaxy.nameOf(id) },
            arrivedSystem = arrivedSystem,
        )
    /**
     * 推进全息星图一帧：位置与飞行状态一起喂进去。
     *
     * ## 为什么飞船位置"从最深那一级开始试"
     *
     * 星图坐标只认 id（`StarMapTargets.positionOf`）：行星系 id 比星系 id 更精确，
     * 星系 id 比团 id 更精确。先试行星系，抵达之后标记才会落在那个星系里的具体光点上，
     * 而不是团中心。
     *
     * **但要降级**（负责人 2026-11-15 决定）：`systemId` 可能根本不在星图里 ——
     * 开局就是 `"Sol"`，于是"我在银河系"这条能解析的真话会被一起丢掉。
     * 现在按 行星系 → 星系 → 星系团 依次试，取第一个能解析的（见 `StarMapTargets.positionOfLocation`）。
     *
     * 三级都解析不到（团外深空 / 星体目标）→ 标记隐藏。**不要**退到原点：
     * 原点在星图上是一个真实存在的坐标，画错比不画更误导。
     *
     * @param session 飞行会话（只读：所在层级、跃迁相位）
     */
    private fun advanceStarMap(session: FlightSession) {
        advanceStarMapGesture()
        starMapHost.frame(
            eyePositionM = currentEyePositionM().toVector3(),
            // 飞行 → 星图的**唯一入口**：一帧一份不可变快照（ADR-0028 D1）。
            // 星图不持有会话，会话在场景重建时被替换也不会留下悬空引用。
            feed = StarMapFlightFeed(
                // 降级解析：`systemId` 常常解析不到（开局就是 `"Sol"`），但不能因此丢掉能解析的上一级。
                // 只有三级都解析不到才返回 null（团外深空），那时标记隐藏。
                shipWorldMpc = starMapHost.shipChartPositionOf(session.location),
                inTransit = session.warp.isInTransit,
                // 导航联动要靠它判定"飞船这一帧在哪一层级天文结构"，否则只能用跃迁进度猜
                shipLocation = session.location,
                lockedTarget = session.warpTarget(),
                // 进「团内虚空」那一帧跃迁相位会回到 IDLE、档位仍是跃迁档：
                // 只看相位会让航线在最长的那一段中途消失（2026-11-27 模拟器实测）
                routeInProgress = session.warp.isInTransit || session.tier().isJump,
            ),
        )
    }

    /**
     * 手柄握持手势 → 星图（模拟玩家用手把星图当三维物体拖拽 / 扭转 / 捏合）。
     *
     * ## 为什么在这里做转换而不是在星图包里读手柄
     *
     * 星图包只认识 [StarMapHand]（位置 + 前向 + 上方向 + 握持），`StarMapGesture`
     * 是纯函数、JVM 可测；手柄的 SDK 类型留在 HUD 适配层。组合根负责这一层翻译
     * （`modular-decoupling.mdc` §四）。
     *
     * ## 为什么要 diff 上一帧
     *
     * "拖拽"是位姿的**变化量**，不是绝对位置。上一帧的输入必须留着做基准，所以
     * [previousStarMapGesture] 是本类的状态。松开握持时清空基准，下次按下不会跳一下。
     *
     * ## 模拟器
     *
     * 恒不返回左手、右手是静态占位位姿（KB C15 / C37）⇒ 这里永远是 `null` 增量，
     * 手势链路在模拟器上只验"没有输入时星图不动"，真机待测。
     */
    private fun advanceStarMapGesture() {
        val hands = hudControllerRay.currentHandPoses()
        // 握持本身就是"玩家正在操作星图"：即使没有位移增量（`StarMapGestureDelta` 为 null），
        // 也要让联动让位，并吞掉握持期间发生的触发事件（规格 R10 / §7.2）。
        starMapHost.setPlayerHolding(hands.any { it.gripHeld })
        val view = starMapHost.controls.view
        val input = StarMapGestureInput(
            yawRadians = view.yawRadians,
            pitchRadians = view.pitchRadians,
            left = hands.firstOrNull { it.hand == ControllerHandPose.Hand.LEFT }?.toStarMapHand(),
            right = hands.firstOrNull { it.hand == ControllerHandPose.Hand.RIGHT }?.toStarMapHand(),
        )
        val previous = previousStarMapGesture
        previousStarMapGesture = input
        starMapHost.applyGesture(StarMapGesture.resolve(previous, input))
    }

    /** HUD 适配层的手部位姿 → 星图手势层认识的 [StarMapHand]。 */
    private fun ControllerHandPose.toStarMapHand(): StarMapHand = StarMapHand(
        gripHeld = gripHeld,
        positionM = positionM,
        forward = forward,
        up = up,
    )

    /**
     * 处理本帧的**跃迁退出**：抵达（装新天体层）与空中退出（清旧天体层）。
     *
     * ## 抵达：不只是行星系，星系 / 星系团的抵达也会落到行星系
     *
     * 速度太高，在星系团或星系的中心位置跳出跃迁是不可能的；飞船是扎进结构后
     * 逐级减速、被**边缘行星系**的引力捕获的（负责人 2026-11-01）。所以三条抵达路径
     * 的窗外表现最终都是同一套行星系视图，差别只在"落到哪个系统"：
     *
     * | 锁定目标 | 窗外 |
     * | --- | --- |
     * | 行星系 | 中心天体居中 + 行星按半长轴铺开（`SystemSkyLayout`） |
     * | 星系 | 该星系边缘行星系的同一套视图 |
     * | 星系团 | 团边缘星系里那个边缘行星系的同一套视图 |
     *
     * ## 为什么在这里而不是 `FlightSession` 里
     *
     * `FlightSession` 是纯飞行域（不认识行星、不认识渲染），它只记下落点与
     * `arrivedTarget`。生成系统、摊成天体、交给渲染都是**组合根**的活 ——
     * 这样换一种"抵达后表现"（例如先放一段减速动画）不用碰飞行域。
     *
     * ## 为什么用 `drainArrivals()` 而不是 `lastWarpEventValue()`
     *
     * `WarpEvent` 是一次性事件：`advanceBy` 每帧开头把它清成 `NONE`，**一帧只留最后一次**。
     * 一帧内推进多次时（调试钻取的压缩帧就是这样），中间那次抵达的事件会被下一子步清掉，
     * 组合根于是完全错过那个目标 —— 实测漏掉了「星系团」与「星系」两次抵达，
     * 只有落在最末子步的行星系被处理。
     *
     * `drainArrivals()` 返回本帧**全部**抵达（按先后顺序），逐个处理：
     * 每条都会重装天体层、各记一条日志；视觉上最后一次自然覆盖前面的，
     * 而"到过哪几层"不再被压缩帧吃掉。`deltaSeconds == 0` 的纯刷新帧队列为空，
     * 自然不会重复处理。
     *
     * @param session 飞行会话（只读：待处理的抵达 / 空中退出队列）
     */
    /**
     * 抵达前**后台**预加载落点天体，主线程只 bind（2026-11-03）。
     *
     * 请求去 [ArrivalBodyPreload]；Ready 后挂网格但**隐藏**真天体，窗口期走信标。
     * Failed 也写 [preloadedSystemId] 放行门 1。
     *
     * @param session 飞行会话（只读 [FlightSession.predictedLanding]）
     */
    private fun preloadArrivalBodies(session: FlightSession) {
        val landing = session.predictedLanding ?: return
        // 全流程证据：预加载请求只在换落点那一刻写一次（同一趟不重复）
        if (flowPreloadRequestedSystemId != landing.system.id) {
            flowPreloadRequestedSystemId = landing.system.id
            // 装载计时的起点：与"发出预加载请求"同刻（排期第一优先级的实测输入）
            session.noteLoadStarted(LegLoadStage.SYSTEM_TO_ARRIVAL, System.currentTimeMillis())
            flowStage(
                FlowStage.ARRIVAL_BODIES,
                "PRELOAD_REQUEST",
                "落点=${landing.system.name} 中心=${landing.centerName}" +
                    " 距离=${"%.4f".format(Locale.US, landing.distanceFromCenterAu)}AU",
            )
        }
        arrivalBodyPreload.request(landing)
        when (val state = arrivalBodyPreload.stateOf()) {
            is ArrivalBodyPreload.State.Ready -> {
                if (preloadedSystemId == state.systemId) {
                    // 已 bind 过：窗口期内只更新信标
                    updateWarpExitBeacon(session, state.centerDirection)
                    return
                }
                // 装载实测收口：把"请求 → 就绪"的实际秒数并进本阶段的估计
                session.noteLoadFinished(
                    LegLoadStage.SYSTEM_TO_ARRIVAL,
                    System.currentTimeMillis(),
                )?.let { seconds ->
                    Log.i(
                        TAG_EDITOR_HOST,
                        "ARRIVAL-PRELOAD: 装载实测 ${"%.2f".format(Locale.US, seconds)} s" +
                            " · ${session.loadEstimatorReading()}",
                    )
                }
                bindPreloadedArrival(state)
                updateWarpExitBeacon(session, state.centerDirection)
            }
            is ArrivalBodyPreload.State.Failed -> {
                if (preloadedSystemId != state.systemId) {
                    preloadedSystemId = state.systemId
                    // 失败也要收口，否则那条计时永远开着，下一次装载的实测会被拉长
                    session.noteLoadFinished(
                        LegLoadStage.SYSTEM_TO_ARRIVAL,
                        System.currentTimeMillis(),
                    )
                    flowStage(
                        FlowStage.ARRIVAL_BODIES,
                        "PRELOAD_FAIL",
                        "落点=${state.systemId} 原因=${state.reason}（放行到站）",
                    )
                    Log.w(
                        TAG_EDITOR_HOST,
                        "ARRIVAL-PRELOAD: 落点 ${state.systemId} 失败（${state.reason}），放行到站",
                    )
                }
            }
            else -> Unit
        }
    }

    /**
     * 装载驱动节奏的**变化即记**探针（2026-11-26）。
     *
     * 只在相位 / 档位 / 入场级别这类**语义状态**变化时写一行，否则每 5 s 补一行进度，
     * 避免每帧刷日志把 logcat 环缓冲冲掉（BUG-0179 / BUG-0128 的教训，本轮 BUG-0206 复发）。
     * 三段的名字与数值直接来自 `LegPacingPlanner.statusText`：
     *
     * - `装载 x.x s / 估计 y.y s` —— 装载阶段（速度已压到本档下限）
     * - `飞行表演 x.x s · 剩余 … ly` —— 飞行段（距离误差在此吸收）
     * - `抵达表演 x.x s` —— 贴脸表演 5–10 s
     *
     * @param session 飞行会话（只读）
     */
    private fun traceLegPacing(session: FlightSession) {
        val base = session.approachStatusText()
        val awaiting = session.isAwaitingTargetLoad
        // 追加读数（§9.1：`入场级别=` / `装配窗口剩余=` / `超时=`）；没接管时为 null
        val detail = session.approachPaceDetailText()
        val text =
            when {
                base == null -> null
                awaiting -> "$base · 等装载" + (detail?.let { " · $it" } ?: "")
                else -> base + (detail?.let { " · $it" } ?: "")
            }
        // 指纹只认语义状态；`text` 里的秒数每帧都变，不能当变化检测
        val key = if (text == null) null else session.approachPaceTraceKey()
        if (!paceTraceGate.shouldLog(key, System.nanoTime())) return
        if (text == null) {
            Log.i(TAG_EDITOR_HOST, "PACE: 结束（不再接管）· ${session.loadEstimatorReading()}")
        } else {
            Log.i(
                TAG_EDITOR_HOST,
                "PACE: $text · 档=${session.tier().titleZh} · ${session.loadEstimatorReading()}",
            )
        }
    }

    /**
     * 每帧推进**渲染分级**（方案 `docs/design/render-target-tiers-and-leg-pacing.md` §10 第 6 步）。
     *
     * ## 三步，顺序不能换
     *
     * ① **入场级别降级**（§6.3 ③）：装载超时把本段入场级别降一档，必须排在喂泵之前 ——
     *   降级改的是 `budget.arrivalTier`，本帧之后所有判定都该看到新值。
     * ② **喂泵**：窗外天体表 + 眼位前向（**同一坐标系**，都是 Stage）→ 角色 / 层级 / 队列。
     * ③ **报就位**：只认"数据层真的就绪"。分级流水线接手的是画法，数据前提仍由
     *   `ArrivalBodyPreload` 回答（§8.3）；Step 7 把建件按层级分流之后，这里才换成
     *   "某个层级真的建出来了"。
     *
     * ## 坐标系
     *
     * `SkyBody.direction` 是**天球系**，模型 / 眼位在**Stage 系**，两者差 `state.skyRotation`
     * （天球 → 舱室，ADR-0015 §2.6）。候选方向先乘它再送进分类器，眼位前向直接用 Stage 系 ——
     * 不转换的话"视线夹角"会差一整个船体姿态，主目标会选错。
     *
     * @param session 飞行会话（只读；取锁定目标 / 入场级别 / 装载估计）
     * @param state 本帧飞行状态（读 `skyRotation`）
     * @param eyeForward 本帧眼位前向（Stage 系，单位化；与判档共用同一份平滑值）
     * @param eyeTrusted 眼位是否可信；不可信时**整帧不判**（BUG-0054 的同类错误）
     * @param deltaSeconds 本帧步长（秒）
     */
    private fun advanceRenderTiers(
        session: FlightSession,
        state: FlightState,
        eyeForward: Vec3,
        eyeTrusted: Boolean,
        deltaSeconds: Float,
    ) {
        val nowSeconds = System.nanoTime() * NANOS_TO_SECONDS
        // ⓪ 先结**上一帧**的账：把渲染侧实际画出来的档位逐天体报给流水线。
        // 必须排在 `update` 之前 —— 本帧的 `PortholeSpace` 刷新用的是上一帧的计划，
        // 所以"计划 → 实际"天然差一帧，这一帧的差就是上一帧计划的兑现结果。
        reportDrawnTiersOfLastFrame(nowSeconds)
        // ① 装载超时 ⇒ 入场级别降一档（同一段只降一次，由会话去重）
        val degraded = session.takeArrivalTierDegradation()
        if (degraded != null) {
            val applied = renderTierPump.degradePrimaryArrivalTier(degraded, nowSeconds)
            Log.i(
                TAG_EDITOR_HOST,
                "PACE-DEGRADE: 入场级别→${degraded.titleZh}" +
                    if (applied == null) "（分级流水线未接管，仅记日志）" else "",
            )
        } else if (session.markArrivalDegradationIgnored()) {
            // 抵达表演内作废（方案 §16.6 ①）：留一行，好和"根本不满足降级条件"区分开。
            Log.i(
                TAG_EDITOR_HOST,
                "PACE-DEGRADE: 忽略降级 原因=抵达表演已开始",
            )
        }
        // 预算缺口（§6.6）：不自动升档，只留一行读数。
        // 去重键是「航段 × 档位」而不是文本（BUG-0206：读数里 `需=` / `顺延=` 是连续浮点，
        // 拿文本做变化检测会在爬档那几秒刷出上百行）。
        val deficit = session.paceBudgetDeficitText()
        if (deficit != null && session.markPaceBudgetWarned()) {
            Log.w(TAG_EDITOR_HOST, "PACE-BUDGET: $deficit")
        }
        // ② 眼位不可信 / 窗外没有天体：这一帧不判档
        if (!eyeTrusted || arrivedBodies.isEmpty()) {
            drainRenderTierLogs()
            return
        }
        val skyToStage = state.skyRotation
        val candidates =
            arrivedBodies.map { body ->
                RenderCandidate(
                    id = renderTargetIdOf(body),
                    direction = skyToStage.rotate(body.direction).toDoubleVec3(),
                    physicalHalfAngleDegrees = body.effectivePhysicalHalfAngleDegrees.toDouble(),
                    displayHalfAngleDegrees = body.halfAngleDegrees.toDouble(),
                    kind = renderBodyKindOf(body.kind, body.discSkin),
                    // 离地高度由 T2 / T3 曲壳带自己回答（它才知道地形高度）。
                    // 本流水线封顶 `PROXY`，高度那一支在这里恒不触发 —— 见 pump 的 `pipelineCeiling`。
                    altitudeAboveGroundM = Double.POSITIVE_INFINITY,
                )
            }
        val output =
            renderTierPump.update(
                RenderTierFrameInput(
                    nowSeconds = nowSeconds,
                    deltaSeconds = deltaSeconds.toDouble(),
                    candidates = candidates,
                    forward = eyeForward.toDoubleVec3(),
                    navTargetId = session.warp.target?.id,
                    loadEstimateSeconds =
                        session.loadEstimateSecondsOf(LegLoadStage.SYSTEM_TO_ARRIVAL),
                    arrivalTier = session.approachArrivalTier() ?: RenderTier.PROXY,
                ),
            )
        // ③ 把计划交给渲染侧（唯一写者）：`PortholeSpace` 只读它选建件路径。
        // `render tiers off` 时 `output.tiers` 为空 ⇒ 渲染侧完整退回旧阈值（评审 R18）。
        space?.renderTierPlan = output.tiers
        // ④ 建件失败的那几颗立刻降级（§8.2 第 4 条）：失败原因来自**真的去建了**的那一处，
        // 不是"计划与实际不符"推出来的（后者会把"注视锥外"误判成失败）。
        reportTierBuildFailures()
        drainRenderTierLogs()
    }

    /**
     * 逐天体实际档位的一行读数（`render tiers status` 用）。
     *
     * 只看 `就位=N` 分不出"这 15 颗分别画到了哪一档"，也分不出"低模球真的接管了没有"。
     * 这一行按层级聚合计数，是"逐天体拆档"唯一能从日志里读到的证据。
     *
     * @return 形如 `实际=15[低模=1 贴片=14]`；没有天体时 `实际=无`
     */
    private fun drawnTierReading(): String {
        val drawn = space?.drawnTierPlan ?: return "实际=无"
        if (drawn.isEmpty()) return "实际=无"
        val counts = drawn.values.groupingBy { it }.eachCount()
        val parts =
            counts.entries
                .sortedBy { it.key.ordinal }
                .joinToString(" ") { "${it.key.titleZh}=${it.value}" }
        return "实际=${drawn.size}[$parts]"
    }

    /**
     * 把 `PortholeSpace` 本帧的**逐天体实际档位**转给分级泵（`reportDrawn`）。
     *
     * 就位事件必须来自真实建件（方案 §8.1）：这里读的是"这一帧真的走了哪条画法"，
     * 而不是"计划要求哪一档"。
     *
     * ## 为什么每帧都报，而不是只在换档时报
     *
     * `onReady` 的作用不只是"记下到了哪一档"，它还负责把登记项的状态从 `BUILDING` 拉回
     * `READY`。只报变化的话，流水线每一帧都会重新开始"再往上一档"的建件，状态反复停在
     * `BUILDING` —— `render tiers status` 就会看起来像"有人在建、永远建不完"。
     * 每帧报一次的代价只是几十次 `HashMap` 写入，换来的是读数与实际一致。
     *
     * 换档时的额外动作只有一个：把该天体的失败记录清掉（修好了就要能再报坏）。
     *
     * ## 表里消失的天体为什么不报
     *
     * 离开视野 / 离开行星系时表项消失，那是"现在不画"，不是"建失败"。流水线的
     * `cancel` / 闲置释放会处理它；在这里补一条失败会把入场级别无故降掉。
     *
     * @param nowSeconds 单调时钟（秒）
     */
    private fun reportDrawnTiersOfLastFrame(nowSeconds: Double) {
        val drawn = space?.drawnTierPlan ?: return
        if (drawn.isEmpty()) {
            if (lastReportedDrawnTier.isNotEmpty()) lastReportedDrawnTier.clear()
            return
        }
        for ((id, tier) in drawn) {
            val changed = lastReportedDrawnTier[id] != tier
            lastReportedDrawnTier[id] = tier
            renderTierPump.reportDrawn(id, tier, nowSeconds)
            if (changed) {
                // 修好了就把失败记录清掉：下一次真的再坏一次还要能报（否则永远只报第一次）
                reportedTierFailures.removeIf { it.startsWith("$id｜") }
            }
        }
        lastReportedDrawnTier.keys.retainAll(drawn.keys)
    }

    /**
     * 把 `PortholeSpace` 本帧**建件失败**的天体转给分级泵（`reportFailed`）。
     *
     * 同一次失败只报一次：流水线降级本身是幂等的，但重复报会持续压 `buildCeiling`，
     * 让"下一次真的修好了"也升不回去。
     */
    private fun reportTierBuildFailures() {
        val failures = space?.failedTierPlan ?: return
        if (failures.isEmpty()) return
        for ((id, tier) in failures) {
            val key = "$id｜${tier.name}"
            if (!reportedTierFailures.add(key)) continue
            // 失败记录同时把"已就位"那一档作废：下一次它真的建出来时会再报一次 drawn
            lastReportedDrawnTier.remove(id)
            renderTierPump.reportFailed(id, tier, "渲染侧建件失败")
            Log.w(TAG_EDITOR_HOST, "LOAD-STAGE: $id ${tier.titleZh} 建件失败，按降级继续")
        }
    }

    /** 落本泵攒下的探针行（`RENDER-TARGET` / `TIER-SWITCH` / `LOAD-RELEASE` / `LOAD-DEGRADE`）。 */
    private fun drainRenderTierLogs() {
        for (line in renderTierPump.drainLogLines()) Log.i(TAG_EDITOR_HOST, line)
    }

    /**
     * 窗外天体在本项目里的**目标 id**：`bodyId` 优先（与 `WarpTarget.id` 同规则），
     * 老快照没有时退回显示名（与 `systemBodyTargetsOf` 的兜底口径一致）。
     */
    private fun renderTargetIdOf(body: SkyBody): String = body.bodyId ?: body.label

    /**
     * 把后台 Ready 的落点天体绑到窗外：真天体隐藏 + 逼近归零 + 锁定候选。
     *
     * @param ready 预加载完成载荷
     */
    private fun bindPreloadedArrival(ready: ArrivalBodyPreload.State.Ready) {
        space?.showSkyBodies(ready.bodies)
        space?.beginStarApproach()
        space?.setCenterBodyVisible(false)
        flight?.setSystemBodies(
            systemBodyTargetsOf(ready.system, ready.bodies, ready.observerDistanceAu),
        )
        preloadedSystemId = ready.systemId
        flowStage(
            FlowStage.ARRIVAL_BODIES,
            "PRELOAD_READY",
            "落点=${ready.systemId} 天体=${ready.bodies.size}" +
                " 抵达距=${"%.4f".format(Locale.US, ready.observerDistanceAu)}AU（后台已就绪，真天体隐藏）",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "ARRIVAL-PRELOAD: 落点天体就绪（后台） ${ready.systemId} ${ready.system.summary()} " +
                "天体=${ready.bodies.size} 抵达距=${"%.4f".format(ready.observerDistanceAu)}AU 真天体=隐藏",
        )
    }

    /**
     * 10 s 窗口内推进跃迁信标；窗口未开则清信标。
     *
     * @param session 飞行会话
     * @param centerDirection 目标中心方向
     */
    private fun updateWarpExitBeacon(session: FlightSession, centerDirection: Vec3) {
        val warp = session.warp
        if (!warp.isWithinCaptureWindow) {
            space?.clearWarpExitBeacon()
            return
        }
        val beacon = WarpExitBeacon.fromWindowSecondsLeft(warp.countdownSeconds)
        space?.showWarpExitBeacon(
            direction = centerDirection,
            halfAngleDegrees = beacon.halfAngleDegrees.toFloat(),
            brightness = beacon.brightness.toFloat(),
        )
    }

    /**
     * 推进抵达扑面：观测距从"看得见整个行星系"收到落点距（负责人 2026-11-15 口径）。
     *
     * ## 为什么三样东西必须共用同一个观测距
     *
     * 旧实现里行星走 `SystemSkyLayout`（显示约定，1.6°–34° 等分），轨道线走
     * `SystemOrbitRings`（物理半长轴投影），两套排布连方位哈希都不同源 ⇒ 抵达第一眼
     * 必然是"恒星浮在环外、环线绕着别的中心"。现在中心天体 + 行星（`SystemSkyFromCruise`）
     * 与轨道线（`SystemOrbitRings.pathsOf`）拿的是**同一份** `renderCruise`：
     * 同源 ⇒ 恒星在环心、行星连着自己的环，扑面只是观测距在收。
     *
     * ## 节流
     *
     * 天体走 `updateCruiseSkyBodies`（只写 Transform，毫秒级）每帧更新；
     * 轨道线重建一次 79–95 ms（BUG-0065），按 [ArrivalApproach.RING_STEPS] 格节流。
     *
     * @param system 正在扑面的行星系
     * @param starDir 主星天球方向（到站船头）
     * @param deltaSeconds 本帧秒数；非正值只重画不推进
     */
    private fun advanceArrivalApproach(
        system: com.spacetraveler.universe.PlanetarySystem,
        starDir: Vec3,
        deltaSeconds: Float,
    ) {
        val elapsed = arrivalApproachElapsedSeconds ?: return
        val advanced =
            if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
                (elapsed + deltaSeconds).coerceAtMost(ArrivalApproach.APPROACH_SECONDS.toFloat())
            } else {
                elapsed
            }
        val progress = (advanced / ArrivalApproach.APPROACH_SECONDS.toFloat()).coerceIn(0f, 1f)
        val distanceAu =
            ArrivalApproach.observerDistanceAu(
                farDistanceAu = arrivalApproachFarAu,
                nearDistanceAu = arrivalApproachNearAu,
                progress = progress,
            )
        val renderCruise = ArrivalApproach.cruiseAt(distanceAu)
        val bodies =
            perfTrace("ST/approachBodies") {
                SystemSkyFromCruise.bodiesOf(system, renderCruise, starDir)
            }
        space?.updateCruiseSkyBodies(
            bodies = bodies,
            centerRadiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
            centerDistanceAu = renderCruise.distanceToStarAu(),
            arrivalDistanceAu = arrivalApproachNearAu,
            system = system,
            cruise = renderCruise,
        )
        // 轨道线：按进度分格重建（12 格 ≈ 每 0.42 s 一次，总开销约 1 s）
        val step = (progress * ArrivalApproach.RING_STEPS).toInt()
        if (step != arrivalApproachRingStep) {
            arrivalApproachRingStep = step
            perfTrace("ST/approachOrbitRings") {
                refreshOrbitRings(
                    system = system,
                    cruise = renderCruise,
                    starStageDirection = starDir,
                    lockedPlanetName = null,
                    force = true,
                )
            }
        }
        if (progress >= 1f) {
            // 终态：锁定候选与换墙重建用的那份必须是**到站**排布，不是最后一帧的插值
            val docked = ArrivalApproach.cruiseAt(arrivalApproachNearAu)
            val finalBodies = SystemSkyFromCruise.bodiesOf(system, docked, starDir)
            arrivedBodies = finalBodies
            flight?.setSystemBodies(
                systemBodyTargetsOf(system, finalBodies, arrivalApproachNearAu),
            )
            refreshOrbitRings(
                system = system,
                cruise = docked,
                starStageDirection = starDir,
                lockedPlanetName = null,
                force = true,
            )
            // 扑面结束：定档解除。此刻星体本来就是终态角径、终态层级，解除不会引起换档
            // （见 `ArrivalTierPin`：定档只借白闪那一帧把层级提前，不延长它）。
            renderTierPump.releaseArrivalPin("扑面结束")
            arrivalApproachElapsedSeconds = null
            arrivalApproachRingStep = -1
            flowStage(
                FlowStage.ARRIVAL_APPROACH,
                "END",
                "日距=${"%.4f".format(Locale.US, distanceAu)}AU 天体=${finalBodies.size}" +
                    " 轨道线=${orbitRingRefresh.drawnRingCount}" +
                    " 主星半角=${"%.2f".format(finalBodies.firstOrNull()?.halfAngleDegrees ?: 0f)}°",
            )
            Log.i(
                TAG_EDITOR_HOST,
                "ARRIVAL-APPROACH: 扑面结束 日距=${"%.4f".format(distanceAu)}AU " +
                    "天体=${finalBodies.size} 轨道线=${orbitRingRefresh.drawnRingCount} " +
                    "主星半角=${"%.2f".format(finalBodies.firstOrNull()?.halfAngleDegrees ?: 0f)}°",
            )
            return
        }
        arrivalApproachElapsedSeconds = advanced
    }

    /**
     * 按标签在**当前行星系**里找目标天体的中心与半径。
     *
     * 查的是 [SystemBodyTable] —— 与 `applyProximity` / 窗外天体 / 遮挡判定**同一张表**，
     * 所以"导航瞄准的点"与"画出来的那颗"不可能各算一套（BUG-0057 的教训）。
     *
     * **必须按显示名匹配**：生成行星系的行星名带序号后缀（`…-b` / `…-c`，见
     * `VirtualDesignation.planetNameOf`），而 `systemBodyList()` / 航点标签用的就是显示名。
     * 拿原始 `planet.name` 比较只对母星系成立，生成系里每一帧都会"拿不到天体几何"
     * ⇒ 航线永远停在 `SEEKING` 且船不动（BUG-0178 根因 2，2026-11-23 模拟器实测）。
     *
     * 2026-11-30：恒星分支由 `SystemBodyTable` 统一补齐 —— 旧实现在这里手写两段遍历
     * （只有行星与卫星），恒星航点永远查不到几何（BUG-0231）。
     *
     * @param starDir 该行星系中心在天球上的方向（`VirtualDesignation` 算显示名要用它；
     *   与摆位时 `bodiesOf` 拿到的必须是同一个方向，否则名字会与窗外对不上）
     * @return 找不到（不在本系 / 本帧表里没有）时 `null`
     */
    private fun waypointBodyGeometryOf(
        system: PlanetarySystem,
        planetCenters: List<DoubleVec3>,
        moonEntries: List<Pair<Moon, DoubleVec3>>,
        starDir: Vec3,
        label: String,
    ): SkyBodyDatum? =
        SystemBodyTable.find(
            bodies = SystemBodyTable.bodiesOf(system, starDir, planetCenters, moonEntries),
            label = label,
        )

    /** 清空三个姿态轴（导航任务结束 / 取消时用；只发"不转"，不写姿态）。 */
    private fun clearWaypointApproachAxes(session: FlightSession?) {
        val control = session ?: return
        control.setAxis(FlightAxis.YAW, 0f)
        control.setAxis(FlightAxis.PITCH, 0f)
        control.setAxis(FlightAxis.ROLL, 0f)
    }

    /**
     * 跃迁出航前**先绕开挡路的天体**（需求 2026-11-30）。
     *
     * ## 判据
     *
     * 从船出发、沿当前锁定目标的**天球方向**做一条射线，扫当前行星系的天体
     * （主星 + 行星 + 卫星）：射线到球心的最近距离 < 半径 ⇒ 挡路。
     * 这与"视野最大天体"不同：挡路的那颗往往很小，但正好在航线上（[PathClearance] 的类注释）。
     *
     * ## 动作
     *
     * | 状态 | 做什么 |
     * | --- | --- |
     * | 被挡 | 朝"贴着遮挡盘面边缘切出"的方向转（[PathClearance.detourDirectionUnit]），并让升档锁保持 |
     * | 清空 | 放开升档锁；玩家杆位仍在跃迁区时，下一帧档位状态机会自己进入充能 |
     *
     * **不推杆**：杆位是玩家的意图。绕行期间只拦"升跃迁档"，不改杆位 ——
     * 若这里把杆位拨回巡航区，清空之后跃迁就不会自动开始，等于要玩家再推一次。
     *
     * ## 谁优先级更高
     *
     * 航线导航（`waypointApproachLabel`）与地表接近进行中时本函数直接让位：
     * 那时"去哪"由航线定，而航点若是本系天体，它本来就不可跃迁，不存在出航射线。
     *
     * @param cruise 本帧的船位（系内局部，AU）
     */
    private fun advanceWarpDepartureClearance(
        session: FlightSession,
        state: FlightState,
        starDir: Vec3,
        system: PlanetarySystem,
        planetCenters: List<DoubleVec3>,
        moonEntries: List<Pair<Moon, DoubleVec3>>,
        cruise: SystemCruiseState,
    ) {
        if (waypointApproachLabel != null ||
            landingDescentActive ||
            surfaceApproach.phase != SurfacePhase.IDLE
        ) {
            if (departureDetourActive || departureCourse.activeBlockerLabel != null) {
                departureCourse.reset()
                departureDetourActive = false
            }
            return
        }
        val target = session.warpTarget()
        if (target == null || target.kind.isCelestialBody || session.warp.phase != WarpPhase.IDLE) {
            val wasActive = departureDetourActive || departureCourse.activeBlockerLabel != null
            if (wasActive) {
                departureCourse.reset()
                departureDetourActive = false
            }
            return
        }
        val localDirection =
            SystemSkyFromCruise.localDirectionOf(target.direction, starDir).toDoubleVec3()
        val bodies = obstructionBodiesOf(system, starDir, planetCenters, moonEntries)
        val decision =
            departureCourse.advance(
                shipAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu),
                departureDirectionUnit = localDirection,
                bodies = bodies,
                maxDistanceAu = departureDetachDistanceAu(system),
            )
        val aim = decision.aimDirectionUnit
        if (!decision.active || aim == null) {
            departureDetourActive = false
            if (decision.justCleared) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "NAV: 跃迁出航射线已清空（目标=${target.name} 绕行=${departureCourse.legsFlown}段），" +
                        "允许升跃迁档",
                )
                FlightTrace.line(TraceChannel.NAV) {
                    "出航射线清空 目标=${target.name} 绕行段=${departureCourse.legsFlown}"
                }
            }
            return
        }
        departureDetourActive = true
        val skyDirection =
            SystemSkyFromCruise.stageDirectionOf(
                localDirection = Vec3(aim.x.toFloat(), aim.y.toFloat(), aim.z.toFloat()),
                starStageDirection = starDir,
            )
        val bearingBody = state.shipAttitude.conjugate().rotate(skyDirection)
        val steering = ApproachSteering.steeringCommandFor(bearingBody)
        session.setAxis(FlightAxis.YAW, steering.yawAxis)
        session.setAxis(FlightAxis.PITCH, steering.pitchAxis)
        session.setAxis(FlightAxis.ROLL, 0f)
        // 档位：只在本帧升档没被**干扰锁存**锁住时拉超巡。用 `upshiftLockLatched`
        // （近距离天体的锁存）而不是 `session.upshiftLocked`：后者包含本函数自己写的
        // "出航绕行"那一位，拿它当条件会导致绕行第一帧拉到超巡、第二帧又降不回去。
        // 真在干扰带里时强拉超巡会被强制退超巡每帧打回（与 BUG-0192 同一形态）。
        if (!upshiftLockLatched && session.tier() == ThrottleTier.SUBLIGHT) {
            session.setTier(ThrottleTier.SUPERCRUISE)
        }
        val now = System.nanoTime()
        if (now - departureLogNanos >= WAYPOINT_STEER_LOG_INTERVAL_NANOS) {
            departureLogNanos = now
            val blocker = decision.blocker
            val bearingLength = sqrt(
                bearingBody.x * bearingBody.x +
                    bearingBody.y * bearingBody.y +
                    bearingBody.z * bearingBody.z,
            )
            val offDegrees =
                if (bearingLength > 1e-6f) {
                    Math.toDegrees(acos((-bearingBody.z / bearingLength).coerceIn(-1f, 1f).toDouble()))
                } else {
                    0.0
                }
            Log.i(
                TAG_EDITOR_HOST,
                "NAV: 跃迁出航绕行 目标=${target.name} 遮挡=${blocker?.label ?: "?"} " +
                    "余量=${"%.6f".format(blocker?.clearanceAu ?: 0.0)}AU " +
                    "偏差=${"%.1f".format(offDegrees)}° 档位=${session.tier().titleZh}" +
                    (if (decision.justStarted) "（开始绕行）" else ""),
            )
            FlightTrace.line(TraceChannel.NAV) {
                "出航绕行 目标=${target.name} 遮挡=${blocker?.label ?: "?"} " +
                    "余量=${"%.6f".format(blocker?.clearanceAu ?: 0.0)}AU " +
                    "偏差=${"%.1f".format(offDegrees)}° 档位=${session.tier().titleEn}"
            }
        }
    }

    /**
     * 本帧该不该飞**背面落点绕行门**：该飞就返回门方向，`null` = 按接近壳点 / 球心。
     *
     * ## 什么时候绕
     *
     * 只有两个条件同时成立：`WaypointAim` 判定为**夹取**（落点在安全锥外），
     * 且船离天体中心还远于 `MIN_CORRIDOR_DISTANCE_SHELL_MULTIPLE × 接近壳`。
     *
     * - 同侧落点从不绕行（一次都不许）：直线到接近壳点本来就安全，绕行只会多飞。
     * - 太靠近壳时不绕：横向残差本来就归地表接近段的横向对准，爬升到 6×壳 不划算。
     * - 船在门**以内**（低空）也要绕：门在 6×壳 本来就在头顶，直线爬升过去是安全的；
     *   不允许"从低门绕过去"，那会让末段穿过天体（见 [DetourGates] 类注释的表格）。
     *
     * ## 为什么门是静态的
     *
     * 夹取式瞄准点每帧定在"当前船方向 + 80°"，船转多少它跟着转多少，
     * 分离角永远收不掉（背面落点实测卡在 75°）。门一旦算出就不再改，
     * 船才会真的沿大圆绕过去；到门后才重算下一段（180° 情形最多两段）。
     *
     * 状态机本体在 [DetourCourse]（JVM 可测），这里只负责"新段时打一条日志"。
     *
     * @param aim `WaypointAim.aimDirectionOf` 的结果；`null` = 没有落点 / 几何退化
     */
    private fun detourGateDirectionOf(
        shipDirectionAu: DoubleVec3,
        targetDirection: DoubleVec3?,
        aim: AimDirection?,
        distanceAu: Double,
        shellAu: Double,
        gateRadiusAu: Double,
    ): DoubleVec3? {
        val decision =
            waypointDetour.advance(
                shipDirectionUnit = shipDirectionAu,
                targetDirectionUnit = targetDirection,
                clamped = aim?.clamped == true,
                distanceAu = distanceAu,
                shellRadiusAu = shellAu,
                gateRadiusAu = gateRadiusAu,
            )
        val leg = decision.newLeg ?: return decision.gateDirectionUnit
        // 只有目标方向非空时才可能生成新段（`DetourCourse.advance` 已判）；这里再兜一次，避免 `!!`
        val target = targetDirection ?: return decision.gateDirectionUnit
        val separationDegrees = GroundTrackAlign.angularSeparationDegrees(shipDirectionAu, target)
        Log.i(
            TAG_EDITOR_HOST,
            "NAV-CORRIDOR: 绕行段=${leg.index} 分离=${"%.1f".format(Locale.US, separationDegrees)}° " +
                "本段=转${"%.0f".format(Locale.US, leg.stepDegrees)}° " +
                "剩余=${"%.1f".format(Locale.US, leg.remainingDegrees)}° " +
                "门半径=${"%.2f".format(Locale.US, gateRadiusAu * SurfaceProximity.METERS_PER_AU / 1000.0)}km" +
                "（${"%.1f".format(Locale.US, DetourGates.GATE_RADIUS_SHELL_MULTIPLE)}×接近壳）" +
                " 球心距=${"%.6f".format(Locale.US, distanceAu)}AU",
        )
        FlightTrace.line(TraceChannel.NAV) {
            "绕行门 段=${leg.index} 分离=${"%.2f".format(Locale.US, separationDegrees)}° " +
                "剩余=${"%.2f".format(Locale.US, leg.remainingDegrees)}° " +
                "球心距=${"%.6f".format(Locale.US, distanceAu)}AU"
        }
        return decision.gateDirectionUnit
    }

    /**
     * 航线导航的**每帧推进**（A2）：转向目标天体 → 请求档位 → 给杆位 → 到接近壳就交回。
     *
     * ## 它只发意图
     *
     * 三样东西全部走 `FlightSession` 的既有入口（与驾驶台按钮同一条路）：
     * 姿态轴（`setAxis`）、档位（`setTier`）、杆位（`setThrottleLever`）。
     * 船位仍由本帧后面的 `advanceSystemCruise` 按"速度 → 位移 → 接近走廊 → 引力井"推进，
     * 所以检查"有没有摆位"只需要看这里有没有写 `systemCruise` —— 没有。
     *
     * ## 为什么"到达"判据是退超巡壳
     *
     * 接近壳 = 天体物理半角 72.5°（`SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG`），
     * 也就是产品切亚光速、T2/T3 接管的那一层。到了它，后续下降由地表接近的
     * `APPROACH` 段（`ReactionSpeedLaw`，任意高度 → 200 m）负责，导航控制器必须**停手**，
     * 否则两边同时改位置 / 姿态会互相打架。
     *
     * ## 档位为什么在壳外 2 倍处切成亚光速
     *
     * 壳内每帧都有"强制退超巡"闸门；若导航控制器每帧再请求超巡，两道闸会每帧对打并刷日志。
     * 提前 2 倍壳距切亚光速（200 km/s 量级），从那里飞到壳只要几秒，观感是一段减速逼近。
     */
    private fun advanceWaypointApproach(
        session: FlightSession,
        state: FlightState,
        starDir: Vec3,
        cruise: SystemCruiseState,
        system: PlanetarySystem,
        planetCenters: List<DoubleVec3>,
        moonEntries: List<Pair<Moon, DoubleVec3>>,
    ) {
        val label = waypointApproachLabel
        if (label == null) {
            waypointDistanceAu = Double.NaN
            clearWaypointCorridor()
            return
        }
        if (landingDescentActive || surfaceApproach.phase != SurfacePhase.IDLE) {
            // 地表接近已经接管位置与姿态（`advanceSurfaceApproach` / 摆平段），导航必须停手。
            // 这里不清 `waypointArrivedLabel`：航线还要靠它判定"到航点上空"。
            waypointApproachLabel = null
            waypointDistanceAu = Double.NaN
            clearWaypointCorridor()
            return
        }
        val geometry =
            waypointBodyGeometryOf(
                system = system,
                planetCenters = planetCenters,
                moonEntries = moonEntries,
                starDir = starDir,
                label = label,
            )
        if (geometry == null) {
            // 2026-11-30：**瞬时的几何缺失不能立刻放弃**。
            // 现场（`route start ... 太阳`）：启动当帧天体表还没重建完，这一帧拿不到几何，
            // 上一版在这里直接 `waypointApproachLabel = null`；而航线执行器认为"意图已发过"
            // （`approachRequestedForIndex` 不变），于是**再也不会重发**，航线永久卡在 SEEKING
            // （BUG-0178 的同一句日志、新的失败形态：一次瞬时缺失 = 永久取消）。
            // 现在给 2 s 容忍窗口：期间每帧重试，超过才真正放弃（并在日志里写清等过多久）。
            val nowNanos = System.nanoTime()
            if (waypointGeometryMissSinceNanos == 0L) {
                waypointGeometryMissSinceNanos = nowNanos
                Log.i(TAG_EDITOR_HOST, "NAV: 天体几何暂缺（重试中） 天体=$label")
            }
            val missedSeconds = (nowNanos - waypointGeometryMissSinceNanos) / 1_000_000_000.0
            if (missedSeconds < WAYPOINT_GEOMETRY_MISS_GRACE_SECONDS) {
                clearWaypointApproachAxes(session)
                return
            }
            Log.i(
                TAG_EDITOR_HOST,
                "NAV: 放弃 —— 连续 ${"%.1f".format(missedSeconds)}s 拿不到天体几何 天体=$label",
            )
            clearWaypointApproachAxes(session)
            waypointApproachLabel = null
            waypointDistanceAu = Double.NaN
            waypointGeometryMissSinceNanos = 0L
            return
        }
        waypointGeometryMissSinceNanos = 0L
        val dx = geometry.centerAu.x - cruise.xAu
        val dy = geometry.centerAu.y - cruise.yAu
        val dz = geometry.centerAu.z - cruise.zAu
        val distanceAu = sqrt(dx * dx + dy * dy + dz * dz)
        if (!distanceAu.isFinite() || distanceAu <= DEGENERATE_DISTANCE_AU) {
            waypointDistanceAu = Double.NaN
            return
        }
        // 给遥测的"还在靠近"读数（航线执行器用它判有没有进展）。
        waypointDistanceAu = distanceAu
        // 到达距离：`LAND` 用产品接近壳（半角 72.5°），`FLYBY` 用调用方给的观测倍数。
        // 飞越航点必须停在天体外面（土星环外缘 2.27 R），按接近壳飞会从环内部穿过去。
        val flybyMultiple = waypointStandoffMultiple
        val shellAu =
            if (flybyMultiple > 1.0) {
                geometry.radiusAu * flybyMultiple
            } else {
                geometry.radiusAu / sin(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD)
            }
        val flybyArrival = flybyMultiple > 1.0
        // 到达判据留 2% 余量：瞄准落点时船是**穿过**接近壳上那一点，而不是停在球心距上，
        // 转向死区（1.0°）会让最近点比壳面高 δ²/(2·壳距)（δ = 航迹偏差，地球约几十 km ⇒ 亚公里）。
        // 不留余量时浮点与死区都可能让"最近点永远差一点"，船就飞过去了、不交接。
        val arrivalShellAu = shellAu * (1.0 + WAYPOINT_ARRIVAL_SHELL_TOLERANCE)
        if (distanceAu <= arrivalShellAu) {
            waypointArrivedLabel = label
            waypointApproachLabel = null
            waypointStandoffMultiple = 0.0
            clearWaypointApproachAxes(session)
            // 交回零速：产品的地表接近会立刻接管位置（`requestLanding` 里也会 halt 前进速度），
            // 不清的话这 1–2 帧里 200 km/s 会再吃掉几十公里高度。
            session.setThrottleLever(ThrottleLever.ZERO_SPEED_POSITION)
            if (flybyArrival) {
                // 飞越 / 观察：**不交回地表接近**，停下（零杆）等航线判 `FLYBY_PASSED`。
                // 这里必须显式记一行：它是"看到了"的唯一证据，航线事件那一条只有标签。
                Log.i(
                    TAG_EDITOR_HOST,
                    "NAV-FLYBY: 天体=${geometry.label} 球心距=${"%.6f".format(distanceAu)}AU " +
                        "观测距=${"%.1f".format(flybyMultiple)}R" +
                        "（${"%.6f".format(shellAu)}AU，不交回地表接近）",
                )
                FlightTrace.line(TraceChannel.NAV) {
                    "飞越到达 天体=${geometry.label} 球心距=${"%.6f".format(distanceAu)}AU " +
                        "观测距=${"%.1f".format(flybyMultiple)}R 档位=${session.tier().titleEn}"
                }
                clearWaypointCorridor()
                return
            }
            Log.i(
                TAG_EDITOR_HOST,
                "NAV-ARRIVE: 天体=${geometry.label} 球心距=${"%.6f".format(distanceAu)}AU " +
                    "接近壳=${"%.6f".format(shellAu)}AU（半角=" +
                    "${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}°，已交回地表接近）",
            )
            // TRACE-PROBE(P12) 自动驾驶到达：进入接近壳，交回地表接近。
            FlightTrace.line(TraceChannel.NAV) {
                "自动驾驶到达 天体=${geometry.label} 球心距=${"%.6f".format(distanceAu)}AU " +
                    "接近壳=${"%.6f".format(shellAu)}AU 档位=${session.tier().titleEn}"
            }
            // 落点交接读数（BUG-0191）：到达时刻船正下方是哪一点、离请求落点还差多少大圆弧。
            // 注意 `dx/dy/dz` 是「船 → 天体中心」，船正下方要用反向（中心 → 船）。
            val arrivalDirection =
                DoubleVec3(-dx / distanceAu, -dy / distanceAu, -dz / distanceAu)
            val arrivalLatitudeDeg = SurfaceGeo.latitudeDegrees(arrivalDirection)
            val arrivalLongitudeDeg = SurfaceGeo.longitudeDegrees(arrivalDirection)
            val targetDirection = waypointTargetDirectionLocal
            val arrivalAim =
                targetDirection?.let { WaypointAim.aimDirectionOf(arrivalDirection, it) }
            val remainingAlignM =
                if (targetDirection != null) {
                    GroundTrackAlign.arcDistanceM(
                        arrivalDirection,
                        targetDirection,
                        geometry.radiusAu * SurfaceProximity.METERS_PER_AU,
                    )
                } else {
                    Double.NaN
                }
            val aimText =
                if (arrivalAim == null) {
                    "球心"
                } else {
                    "落点(偏轴=%.1f°%s)".format(
                        Locale.US,
                        arrivalAim.offAxisDegrees,
                        if (arrivalAim.clamped) "·夹取" else "",
                    )
                }
            val alignmentText =
                if (targetDirection == null) {
                    "落点=未指定（按正下方接近）"
                } else {
                    "当前=${"%.3f".format(Locale.US, arrivalLatitudeDeg)}°N," +
                        "${"%.3f".format(Locale.US, arrivalLongitudeDeg)}°E " +
                        "请求=${"%.3f".format(Locale.US, waypointTargetLatitudeDeg)}°N," +
                        "${"%.3f".format(Locale.US, waypointTargetLongitudeDeg)}°E " +
                        "待对准=${"%.1f".format(Locale.US, remainingAlignM / 1000.0)}km 瞄=$aimText" +
                        if (waypointCorridorLegsFlown > 0) " 绕行=${waypointCorridorLegsFlown}段" else ""
                }
            Log.i(TAG_EDITOR_HOST, "NAV-ALIGN: 到达交接 $alignmentText（由地表接近沿大圆弧对准）")
            FlightTrace.line(TraceChannel.NAV) { "到达交接 $alignmentText" }
            clearWaypointCorridor()
            return
        }
        // ---- 遮挡判定（BUG-0192）：谁在本帧占视野最大 ----
        // 抵达别的恒星系后，船常停在主星干扰范围内（半角 75.8°），而下一个航点的直线方向
        // 正好穿过日面。旧控制器只做"沿 船→目标 直线指向"，于是船头指进日面 ⇒ 逃逸锥判否
        // ⇒ 升档锁死 ⇒ 亚光速要飞 370 s 才出 60° 解锁角 ⇒ 180 s 后航点被判"不可达"。
        // 这里先算一次"挡路的天体"与"是不是航点本身"，后面两段共用。
        val shipAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu)
        val obstruction = WaypointClearance.obstructerOf(
            shipAu = shipAu,
            bodies = obstructionBodiesOf(system, starDir, planetCenters, moonEntries),
        )
        val obstructionIsTarget =
            obstruction != null && WaypointClearance.isSameBody(obstruction.centerAu, geometry.centerAu)
        val escapeDirection =
            if (obstructionIsTarget) {
                null
            } else {
                WaypointClearance.escapeDirectionOf(
                    shipAu = shipAu,
                    obstruction = obstruction,
                    targetCenterAu = geometry.centerAu,
                    rearmHalfAngleRad = SurfaceProximity.CRUISE_REARM_HALF_ANGLE_RAD,
                )
            }
        if (escapeDirection != null && obstruction != null) {
            // ---- 第①段：径向离场 ----
            // 不瞄准任何点：走廊只限"往天体收"，往外飞本来就不限速，这一段就是要它放开。
            // 也不能瞄"落点壳点"，那仍是穿日面的方向（这正是旧实现的死结）。
            clearWaypointCorridor()
            val escapeSky =
                SystemSkyFromCruise.stageDirectionOf(
                    localDirection =
                        Vec3(
                            escapeDirection.x.toFloat(),
                            escapeDirection.y.toFloat(),
                            escapeDirection.z.toFloat(),
                        ),
                    starStageDirection = starDir,
                )
            val escapeBearing = state.shipAttitude.conjugate().rotate(escapeSky)
            val escapeSteering = ApproachSteering.steeringCommandFor(escapeBearing)
            session.setAxis(FlightAxis.YAW, escapeSteering.yawAxis)
            session.setAxis(FlightAxis.PITCH, escapeSteering.pitchAxis)
            session.setAxis(FlightAxis.ROLL, 0f)
            // 船头离"径向背离"还有多少度：档位放行要按**本段自己**的锥判，不能看
            // `session.escapeConeAligned`（它只在干扰范围 72.5° 内才可能为真，见 BUG-0192：
            // 60–72.5° 的死区里朝外也升不了档 ⇒ 191 km/s 爬 380 s ⇒ 航点超时）。
            val escapeLength = sqrt(
                escapeBearing.x * escapeBearing.x +
                    escapeBearing.y * escapeBearing.y +
                    escapeBearing.z * escapeBearing.z,
            )
            val escapeOffDegrees =
                if (escapeLength > 1e-6f) {
                    Math.toDegrees(acos((-escapeBearing.z / escapeLength).coerceIn(-1f, 1f).toDouble()))
                } else {
                    0.0
                }
            val escapeAligned =
                escapeOffDegrees <= SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2.0
            // 档位：只有**已对准背离方向**才升超巡。否则同一帧的强制退超巡闸门会把它
            // 打回来，两边每帧对打既走不掉也刷日志（BUG-0192 的现场形态）。
            val escapeTier =
                if (escapeAligned) ThrottleTier.SUPERCRUISE else ThrottleTier.SUBLIGHT
            if (session.tier() != escapeTier) session.setTier(escapeTier)
            session.setThrottleLever(AUTOPILOT_CRUISE_LEVER)
            val now = System.nanoTime()
            if (now - waypointSteerLogNanos >= WAYPOINT_STEER_LOG_INTERVAL_NANOS) {
                waypointSteerLogNanos = now
                val halfAngleDegrees = Math.toDegrees(obstruction.halfAngleRad)
                Log.i(
                    TAG_EDITOR_HOST,
                    "NAV: 干扰离场 天体=${geometry.label} 遮挡=${obstruction.label} " +
                        "半角=${"%.1f".format(halfAngleDegrees)}° " +
                        "解锁角=${"%.1f".format(SurfaceProximity.CRUISE_REARM_HALF_ANGLE_DEG)}° " +
                        "偏差=${"%.1f".format(escapeOffDegrees)}° " +
                        "档位=${session.tier().titleZh}（径向背离，先出干扰带再瞄准点）",
                )
                FlightTrace.line(TraceChannel.NAV) {
                    "干扰离场 天体=${geometry.label} 遮挡=${obstruction.label} " +
                        "半角=${"%.1f".format(halfAngleDegrees)}° 偏差=${"%.1f".format(escapeOffDegrees)}° " +
                        "档位=${session.tier().titleEn} 锥内=$escapeAligned"
                }
            }
            return
        }
        // 1) 转向：系内局部方向 → 天球方向 → 船体局部 → 两轴杆位
        // 三种瞄准点，优先级从上到下：
        // ① 绕行门（背面落点）：静态门放在 3×接近壳 的球面上，船飞过去才收得掉分离角；
        // ② 落点正上方的接近壳点（同侧落点）：直线安全，交接残差几公里；
        // ③ 球心（没指定落点 / 几何退化）。
        //
        // 为什么不能只靠 `WaypointAim` 的夹取：夹取点每帧定在"当前船方向 + 80°"，
        // 船转多少它跟着转多少，分离角是**极限环**（背面落点实测卡在 75° 差）。
        val shipDirectionAu = DoubleVec3(-dx / distanceAu, -dy / distanceAu, -dz / distanceAu)
        val targetDirection = waypointTargetDirectionLocal
        val aim = targetDirection?.let { WaypointAim.aimDirectionOf(shipDirectionAu, it) }
        val separationDegrees =
            if (targetDirection == null) {
                Double.NaN
            } else {
                GroundTrackAlign.angularSeparationDegrees(shipDirectionAu, targetDirection)
            }
        val gateRadiusAu = DetourGates.gateRadiusAu(shellAu)
        val gateDirection =
            detourGateDirectionOf(shipDirectionAu, targetDirection, aim, distanceAu, shellAu, gateRadiusAu)
        // 门在飞就用门半径，否则回到接近壳半径（`aim == null` 时两者都不参与，瞄准球心）
        val steerUnit = gateDirection ?: aim?.directionUnit
        val steerRadiusAu = if (gateDirection != null) gateRadiusAu else shellAu
        val aimXAu = geometry.centerAu.x + (steerUnit?.x ?: 0.0) * steerRadiusAu
        val aimYAu = geometry.centerAu.y + (steerUnit?.y ?: 0.0) * steerRadiusAu
        val aimZAu = geometry.centerAu.z + (steerUnit?.z ?: 0.0) * steerRadiusAu
        // 门的位置同时交给接近走廊当"虚拟天体"：门在天体外侧，往外飞时天体闭合量为负，
        // 走廊不会限速（实测一帧就飞过门）。不喂这一项，绕行段必然刹不住。
        waypointCorridorGatePointAu =
            if (gateDirection != null) DoubleVec3(aimXAu, aimYAu, aimZAu) else null
        // 瞄准点本身（门 / 落点壳点 / 球心）：给"到瞄准点的总步长"限速用。
        // 只限"往天体收"拦不住转身那几秒 —— 超巡速度跟着船头走，转身就是瞬移。
        waypointAimPointAu = DoubleVec3(aimXAu, aimYAu, aimZAu)
        val ax = aimXAu - cruise.xAu
        val ay = aimYAu - cruise.yAu
        val az = aimZAu - cruise.zAu
        val aimDistanceAu = sqrt(ax * ax + ay * ay + az * az)
        val aimSteerDirection =
            if (aimDistanceAu > DEGENERATE_DISTANCE_AU) {
                Vec3((ax / aimDistanceAu).toFloat(), (ay / aimDistanceAu).toFloat(), (az / aimDistanceAu).toFloat())
            } else {
                // 已经在瞄准点上（或退化）：退回瞄球心，不要拿一个零向量去算姿态
                Vec3(
                    (dx / distanceAu).toFloat(),
                    (dy / distanceAu).toFloat(),
                    (dz / distanceAu).toFloat(),
                )
            }
        // ---- 第②段：出干扰带后直线仍穿盘面 → 贴着盘面边缘切出去 ----
        // 半角已经 ≤ 解锁角（60°）时升档不再锁，但"直线穿天体"仍然成立：若照旧瞄落点，
        // 船会再次冲进干扰带、重新锁死（与第①段构成极限环）。规避方向的定义见
        // [WaypointClearance.clearingDirectionUnit]：球面上离目标最近、又不进盘面的那一步。
        //
        // 2026-11-30 起"要躲谁"改由**路径**判定（[PathClearance]）：旧实现用"视野最大天体"，
        // 它可能根本不在航线上（例如船刚离开太阳、太阳在船后），却会让船为它绕远；
        // 反过来，真正挡在航线中间的小行星/卫星半角很小，永远选不成"视野最大"。
        // 航点天体本身永远排除：那是要靠近的目标，由 80° 安全锥负责。
        val pathBlocker =
            PathClearance.worstOf(
                PathClearance.blockersAlongSegment(
                    shipAu = shipAu,
                    targetAu = waypointAimPointAu ?: geometry.centerAu,
                    bodies =
                        obstructionBodiesOf(system, starDir, planetCenters, moonEntries)
                            .filter { !WaypointClearance.isSameBody(it.centerAu, geometry.centerAu) },
                ),
            )
        val clearingDirection =
            if (pathBlocker != null) {
                WaypointClearance.radialOutUnit(shipAu, pathBlocker.centerAu)?.let { radialOut ->
                    WaypointClearance.clearingDirectionUnit(
                        towardTargetUnit =
                            DoubleVec3(
                                aimSteerDirection.x.toDouble(),
                                aimSteerDirection.y.toDouble(),
                                aimSteerDirection.z.toDouble(),
                            ),
                        awayFromBodyUnit = radialOut,
                        halfAngleRad = pathBlocker.halfAngleRad,
                    )
                }
            } else {
                null
            }
        val avoidingObstruction = clearingDirection != null
        val steerDirection =
            if (clearingDirection == null) {
                aimSteerDirection
            } else {
                Vec3(
                    clearingDirection.x.toFloat(),
                    clearingDirection.y.toFloat(),
                    clearingDirection.z.toFloat(),
                )
            }
        val skyDirection = SystemSkyFromCruise.stageDirectionOf(steerDirection, starDir)
        val bearingBody = state.shipAttitude.conjugate().rotate(skyDirection)
        val steering = ApproachSteering.steeringCommandFor(bearingBody)
        session.setAxis(FlightAxis.YAW, steering.yawAxis)
        session.setAxis(FlightAxis.PITCH, steering.pitchAxis)
        session.setAxis(FlightAxis.ROLL, 0f)
        // 2) 档位：壳外 2 倍用行星系超巡；进到 2 倍壳以内交给亚光速（让位给强制退超巡闸门）
        // 还要尊重**升档锁**（`FlightSession.upshiftLocked` = 天体干扰范围 / 世界视界）：
        // 不尊重它会在刚起飞（100 m 地板）那一帧请求超巡，速度一帧冲到几千万 km/s 再被地板刷回，
        // 模拟器实测留下"表面刷回 + 天体半角=1.91°"的假象（A2）。
        val supercruiseOuterAu = shellAu * WAYPOINT_SUPERCRUISE_SHELL_MULTIPLE
        val desiredTier =
            if (session.upshiftLocked || distanceAu <= supercruiseOuterAu) {
                ThrottleTier.SUBLIGHT
            } else {
                ThrottleTier.SUPERCRUISE
            }
        if (session.tier() != desiredTier) session.setTier(desiredTier)
        // 3) 杆位：0.95 是本档前进行程接近满推、但**不进入越界档**（越界区从 0.96 起）
        session.setThrottleLever(AUTOPILOT_CRUISE_LEVER)
        // 4) 读数：1 Hz，够判"在飞 / 在转"
        val now = System.nanoTime()
        if (now - waypointSteerLogNanos >= WAYPOINT_STEER_LOG_INTERVAL_NANOS) {
            waypointSteerLogNanos = now
            val bearingLength =
                sqrt(
                    bearingBody.x * bearingBody.x +
                        bearingBody.y * bearingBody.y +
                        bearingBody.z * bearingBody.z,
                )
            // 船头是船体局部 −Z：内积 = 与目标的夹角余弦（只为读数，不参与控制）
            val forwardDot =
                if (bearingLength > 1e-6f) {
                    (-bearingBody.z / bearingLength).coerceIn(-1f, 1f)
                } else {
                    1f
                }
            val offDegrees = Math.toDegrees(acos(forwardDot.toDouble()))
            val aimText =
                if (gateDirection != null) {
                    "绕行段=${waypointCorridorLegsFlown} 剩余=%.1f° 门=%.1f×接近壳".format(
                        Locale.US,
                        separationDegrees,
                        DetourGates.GATE_RADIUS_SHELL_MULTIPLE,
                    )
                } else if (aim == null) {
                    "瞄球心（无落点）"
                } else {
                    "瞄落点 偏轴=%.1f°%s".format(
                        Locale.US,
                        GroundTrackAlign.angularSeparationDegrees(shipDirectionAu, aim.directionUnit),
                        if (aim.clamped) "（夹到安全锥）" else "",
                    )
                }
            Log.i(
                TAG_EDITOR_HOST,
                "NAV: 飞向 天体=${geometry.label} 球心距=${"%.6f".format(distanceAu)}AU " +
                    "$aimText " +
                    "偏差=${"%.1f".format(offDegrees)}° " +
                    "偏航=${"%.2f".format(steering.yawAxis)} 俯仰=${"%.2f".format(steering.pitchAxis)} " +
                    "档位=${session.tier().titleZh}" +
                    if (avoidingObstruction) " 规避=${pathBlocker?.label ?: "?"}" else "",
            )
            // TRACE-PROBE(P13) 自动驾驶转向读数（1 Hz）：与导航球采样对照，看"船头偏"还是"视差"。
            FlightTrace.line(TraceChannel.NAV) {
                "自动驾驶飞向 天体=${geometry.label} 球心距=${"%.6f".format(distanceAu)}AU " +
                    "偏差=${"%.2f".format(offDegrees)}° 偏航=${"%.2f".format(steering.yawAxis)} " +
                    "俯仰=${"%.2f".format(steering.pitchAxis)} 档位=${session.tier().titleEn} " +
                    "升档锁=${session.upshiftLocked}"
            }
            // TRACE-PROBE(P19) 巡航瞄准：瞄落点还是球心、偏轴多少、有没有被夹到安全锥。
            FlightTrace.line(TraceChannel.NAV) {
                "巡航瞄准 天体=${geometry.label} $aimText 球心距=${"%.6f".format(distanceAu)}AU " +
                    "接近壳=${"%.6f".format(shellAu)}AU"
            }
        }
    }

    /**
     * 本帧参与"视野遮挡"判定的天体表（主星 + 行星 + 卫星）。
     *
     * 半径与近域碰撞**同一个数**（`PlanetLanding.surfaceRadiusAuOf`），这样控制器算出的
     * 半角与 `SURFACE-GATE` 的干扰判定是同一颗球，不会出现"控制器以为没挡住、闸门以为挡住了"。
     * 标签与 `applyProximity` / 航线航点同源（`VirtualDesignation`），日志能直接对上。
     *
     * @param system 当前行星系
     * @param starDir 中心天体在天球上的方向（只用于生成显示名）
     * @param planetCenters 行星中心（系内局部，AU）
     * @param moonEntries 卫星与其中心
     */
    private fun obstructionBodiesOf(
        system: PlanetarySystem,
        starDir: Vec3,
        planetCenters: List<DoubleVec3>,
        moonEntries: List<Pair<Moon, DoubleVec3>>,
    ): List<SkyBodyDatum> =
        // 与航点几何（`waypointBodyGeometryOf`）**同一张表**：新增/改动天体类型只改
        // `SystemBodyTable` 一处，否则"导航能锁上、遮挡判不见"这类分叉会再出现。
        SystemBodyTable.bodiesOf(system, starDir, planetCenters, moonEntries)

    /**
     * 超巡下推进系内语义船位，并**每帧**用径向压缩更新窗外天体。
     *
     * ## 到站后为什么先按住
     *
     * 抵达当帧速度虽已归零，但油门常仍在巡航区，下一子步会立刻拉到超巡标称速度。
     * 抵达逼近动画未完成时**不积分**；完成后用引力井限速。
     *
     * ## 为什么不再 0.2 s 重建真球
     *
     * 旧路径 `showSkyBodies` 按新半角 detach/attach，等价于固定壳距上改尺寸，
     * VR 下会「一顿一顿」。现在走 [PortholeSpace.updateCruiseSkyBodies]
     * （`CelestialDepthCompression`：距离与半径同乘因子，角径保真）。
     *
     * @param session 飞行会话
     * @param state 本帧飞行状态
     * @param deltaSeconds 帧时长
     */
    /**
     * 把当前行星系的**直径**折成超巡速度区间，写进飞行会话（2026-11-18 负责人需求）。
     *
     * ## 规则
     *
     * > 抵达行星系时计算出巡航速度范围，星系内直径飞行最长时间为 10 分钟；
     * > 在虚空中巡航速度则使用当前默认范围。
     *
     * 公式与取值见 [`SystemCruiseBand`]。这里只做两件事：挑出"现在在哪个系"、
     * 调会话的写入口。**判定必须在组合根**——领域层不认识"当前所在系统"这件事。
     *
     * ## 为什么每帧调用
     *
     * 幂等（会话内部比较区间后才写），而"抵达 / 脱离 / 调试直达"有七八条路径
     * （`installDebugArrival`、`handleWarpExit`、`bh`、`SYSTEM-DETACH`…）。
     * 每帧同步一次，就不存在"某条路径忘了更新标定"这一类漏改；
     * 与 `advanceSystemCruise` 里"每帧重算天体中心"是同一个理由。
     *
     * @param system 当前所在行星系；`null` = 虚空（写回默认区间）
     */
    private fun updateSupercruiseBand(system: PlanetarySystem?) {
        val session = flight ?: return
        // "已脱离"也算虚空：`cruiseSystem` 在飞出系之后**不清空**（`advanceSystemCruise`
        // 每帧还要用它算日距），所以只判 null 会让离开太阳系之后仍在用 112c 而不是默认 200c。
        val inVoid = system == null || detachedSystemId == system.id
        val band = if (inVoid) SystemCruiseBand.DEFAULT else SystemCruiseBand.forSystem(system!!)
        val before = session.supercruiseBand()
        session.setSupercruiseBand(band)
        if (session.supercruiseBand() == before) return
        val spanAu = if (inVoid) 0.0 else SystemCruiseBand.spanAuOf(system!!)
        Log.i(
            TAG_EDITOR_HOST,
            String.format(
                Locale.US,
                "SYSTEM-CRUISE-BAND: 系=%s 直径=%.2fAU 超巡=%.0f…%.0fkm/s（直径用时=%.0fs）",
                if (inVoid) "（虚空）" else system!!.id,
                spanAu,
                band.min,
                band.max,
                if (inVoid) 0.0 else SystemCruiseBand.transitSeconds(spanAu, band),
            ),
        )
    }

    private fun advanceSystemCruise(session: FlightSession, state: FlightState, deltaSeconds: Float) {        val system = cruiseSystem ?: return
        val starDir = cruiseStarDirection ?: return
        if (session.location.systemId == null) return
        // 抵达扑面未结束：窗外三样东西（中心天体 / 行星 / 轨道线）共用插值观测距，
        // 这一段时间**不积分船位**（玩家看到的"扑面"是观测距在收，不是船在飞）。
        if (arrivalApproachElapsedSeconds != null) {
            advanceArrivalApproach(system, starDir, deltaSeconds)
            return
        }
        val cruise = systemCruise ?: return
        val arrivalAu =
            if (cruiseArrivalDistanceAu > 0.0) cruiseArrivalDistanceAu else cruise.distanceToStarAu()
        val centerRadiusAu =
            PlanetLanding.centerSurfaceRadiusAuOf(system.centerKind, system.centerMassSolar)
                ?: (system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU)
        val tier = session.tier()
        // 本帧参与"接近走廊"与"贴地判定"的天体中心：主星 + 行星 + 卫星。
        // 只算一次，两个消费者共用（走廊限速 / 贴地判定；以前 `applyProximity` 内部各算一遍）。
        val planetCenters = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        val moonEntries = SystemSkyFromCruise.moonsWithCentersLocalAu(system)
        // ---- 着陆锁存：已经停在 5 m 悬停上，本帧不推进船位（见 `LandingHold`）----
        // 判据里有 `escapeConeAligned`，那是**上一帧**的读数（本帧要等 `live` 算完才有）：
        // 差一帧对"起飞"没有影响，而把这一帧的位移按 0 算才是"停得住"的关键。
        val takeoffRequested =
            landedLatched &&
                session.escapeConeAligned &&
                session.throttleLever() >= LandingHold.TAKEOFF_LEVER
        if (takeoffRequested) {
            landedLatched = false
            // 必须同时把控制器推到 TAKEOFF：只清锁存的话它仍停在 DOCKED，
            // 每帧把船重新摆回 5 m，船起不来（两条解锁路径必须落到同一个状态）。
            surfaceApproach.beginTakeoff()
            flowStage(
                FlowStage.TAKEOFF,
                "LEVER",
                "天体=${landedBodyLabel ?: "?"} 杆位=${formatFixed(session.throttleLever())}" +
                    "（背对天体解除着陆锁存）",
            )
            Log.i(
                TAG_EDITOR_HOST,
                "SURFACE-GATE: 起飞 天体=${landedBodyLabel ?: "?"} " +
                    "杆位=${formatFixed(session.throttleLever())}（背对天体，解除着陆锁存）",
            )
        }
        val heldOnSurface = landedLatched

        // 系内两个档都用语义位移推进船位。
        // 亚光速也必须推进：干扰范围内禁止升档（见下方升档锁），如果亚光速不移动船位，
        // 玩家就永远走不出退出壳 —— 那是死锁，不是"落地准备"。
        // 亚光速上限 200 km/s（2026-11-03 改）：从地球 311 km 高度（退出壳）退到
        // 解锁角 60°（约 986 km）需要约 3.4 s，观感是"天体慢慢缩小"而不是被抽走。
        var live = cruise
        // 船头在**系内局部**的分量：位移积分与逃逸锥判定共用同一份。
        // 以前这两处各算一次（其中逃逸锥那处干脆用天球分量直接点积本地量），
        // 于是"朝向"在两个坐标系之间被比较，符号会翻（BUG-0018）。
        val headingLocal =
            SystemSkyFromCruise.localDirectionOf(
                skyDirection = state.headingDirection(),
                starStageDirection = starDir,
            )
        // ---- 航线导航（A2）：转向 / 档位 / 杆位，只发意图，不摆位 ----
        advanceWaypointApproach(
            session = session,
            state = state,
            starDir = starDir,
            cruise = cruise,
            system = system,
            planetCenters = planetCenters,
            moonEntries = moonEntries,
        )
        // ---- 跃迁出航绕行（2026-11-30）：射线还挡着时先绕，清空才允许升跃迁档 ----
        advanceWarpDepartureClearance(
            session = session,
            state = state,
            starDir = starDir,
            system = system,
            planetCenters = planetCenters,
            moonEntries = moonEntries,
            cruise = cruise,
        )
        if (tier == ThrottleTier.SUPERCRUISE || tier == ThrottleTier.SUBLIGHT) {
            // 已着陆（`LandingHold` 锁存中）：本帧不给位移。`FlightDynamics` 每帧都会按杆位
            // 重新加速，若照常积分，船就会带着 200 km/s 沿地表滑走（2026-11-18 实测 0.2 s 就飞了）。
            val forwardKmPerSecond =
                if (heldOnSurface) 0.0 else state.velocity.forwardKmPerSecond.toDouble()
            val requestedAu =
                SystemCruiseState.distanceAuOf(
                    forwardKmPerSecond = forwardKmPerSecond,
                    deltaSeconds = deltaSeconds.toDouble(),
                )
            // 接近走廊（A1）：按"到目标点的闭合速度 ≤ 距离 ÷ 10 s"限速。
            // 没有它，超巡一帧位移约 10⁶ km（≈78 个地球直径），会直接穿过退出壳
            // 到地表以下再被刷回 —— 那是救援，不是降落（见 `ApproachCorridor` 类注释）。
            // 天体之后还要追加当前**绕行门**：门在天体外侧，往外飞时"到天体的闭合量"为负，
            // 走廊对这一段本来完全不限速（实测一帧飞过门、3 s 到 0.40 AU）。门也是目标点，
            // 用同一条 10 s 到站律，绕行段就成了一可见的指数逼近。
            val corridorTargets =
                buildList(planetCenters.size + moonEntries.size + 2) {
                    add(DoubleVec3.ZERO)
                    addAll(planetCenters)
                    moonEntries.forEach { (_, center) -> add(center) }
                    waypointCorridorGatePointAu?.let { add(it) }
                }
            val corridorAu =
                ApproachCorridor.clampedStepAu(
                    requestedAu = requestedAu,
                    headingLocal = headingLocal,
                    shipAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu),
                    bodyCentersAu = corridorTargets,
                    deltaSeconds = deltaSeconds.toDouble(),
                )
            // 到瞄准点的**总步长**也压同一常数：只限"往天体收"挡不住转身那几秒，
            // 超巡速度跟着船头走，拐个 154° 就从 0.00035 AU 飞到 0.167 AU（实测）。
            val aimCappedAu =
                waypointAimPointAu?.let { aimPoint ->
                    ApproachCorridor.cappedStepTowardAim(
                        stepAu = corridorAu,
                        aimPointAu = aimPoint,
                        shipAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu),
                        deltaSeconds = deltaSeconds.toDouble(),
                    )
                } ?: corridorAu
            val stepAu =
                SystemCruiseState.gravityWellCappedStepAu(
                    requestedAu = aimCappedAu,
                    distanceToStarAu = cruise.distanceToStarAu(),
                    arrivalDistanceAu = arrivalAu,
                    deltaSeconds = deltaSeconds.toDouble(),
                )
            live = cruise.advance(headingLocal, stepAu)
        } else {
            // 跃迁档：**按真实速度**推进出发系的语义船位（2026-11-15，BUG-0099）。
            //
            // 旧实现只在低速 / 超巡积分，于是升到行星系跃迁档之后这个系的船位就冻住了：
            // 主星、行星、轨道线全部钉在原地，玩家一边读着 0.55–4 ly/s 一边看到
            // 轨道线「一直顶在前方」。按 0.55 ly/s 算，一帧就走 ~555 AU ——
            // 出发系本来就该在一两帧内退到幕后，这正是真实尺度下的结果。
            //
            // 不走引力井限速：那道限速是"抵达时别把主星甩出去"的保护，
            // 离站方向没有任何理由减速，否则又会变回"长时间停在原地"。
            live =
                cruise.advance(
                    headingLocal,
                    SystemCruiseState.distanceAuOf(
                        forwardKmPerSecond = state.velocity.forwardKmPerSecond.toDouble(),
                        deltaSeconds = deltaSeconds.toDouble(),
                    ),
                )
        }
        // ---- 已飞出这个行星系：窗外不再挂它的任何东西（2026-11-15，BUG-0099）----
        //
        // 判据用**到主星距离 > 最外轨道 × 4**：那一刻恒星只剩像素点、轨道线缩成
        // 几个角秒，继续画既看不见又每帧重建（`replaceWithMeshModel` 79–95 ms，
        // 见 BUG-0065）。清一次并锁存，等下一次抵达把 `cruiseSystem` 换成新系时自动复位。
        val liveDistanceAu = live.distanceToStarAu()
        if (liveDistanceAu > departureDetachDistanceAu(system)) {
            systemCruise = live
            if (detachedSystemId != system.id) {
                detachedSystemId = system.id
                flight?.setSystemBodies(emptyList())
                session.setUpshiftLocked(false)
                // 升档锁存也要清：它记录的是"贴着某个天体"，离开这个系之后不再成立
                upshiftLockLatched = false
                escapeConeLatched = false
                // 行星系层**销毁**（不是隐藏）：代理 / 星环 / 轨道环 / 系统天体 /
                // 恒星眩光 / 中心天体三层，实体与 GPU 资源一起没。身份 `system.id`
                // 仍留在 `FlightSession`，回访按同一 id 重建（世界尺度契约，见
                // `docs/changes/2026-11-25-world-scale-scene-teardown.md` §2.3）。
                val systemReport = space?.disposePlanetSystemWorld("SYSTEM-DETACH ${system.id}") ?: "无舷窗"
                FlightTrace.line(TraceChannel.RENDER) {
                    "世界拆场 尺度=行星系 原因=SYSTEM-DETACH 星系=${system.id} $systemReport"
                }
                // T2 窗面 / T3 地形 / 地面天空一起撤：这一帧下面直接 return，走不到
                // `advanceSurfaceShellBand`，旧版因此把 36 块地形留在窗心（BUG-0127）
                dropSurfaceOwnership("SYSTEM-DETACH ${system.id}")
                space?.setCenterBodyVisible(false)
                orbitRingRefresh.reset()
                contactBodyLabel = null
                contactAltitudeM = 0.0
                contactHalfAngleDegrees = 0f
                // **本帧到此 return**，走不到下面的天体聚合 ⇒ 干扰读数与降落评估会停在
                // 「离开那一刻」（BUG-0214 实测：起飞后立刻跃迁，`status` 一直报
                // `干扰=是`、`landing status` 一直报 `离地=100 m 天体=地球`，
                // 座舱里还画着那颗已经销毁的天体的逃逸圈）。所以这里显式归零：
                // 不在这个系里 = 没有天体在干扰，也没有脚下可落的地。
                session.setSurfaceInterference(false, false)
                updateLandingAssessment(
                    bodyCenterAu = null,
                    terrain = null,
                    surfaceRadiusM = 0.0,
                    upUnit = null,
                    altitudeM = Double.NaN,
                    label = null,
                    bodyClass = null,
                )
                // 逃逸圈也是同一类派生读数：轴与"画不画"分开存（`lastEscapeAxisStageDirection`
                // + `space.showEscapeRing`），只清 session 的干扰位不会让它消失。
                // 2026-11-27 Loop 3 实测：拆场后 `status` 已报 `干扰=否`，`nav status` 仍报
                // `逃逸圈=有（半角 30°）`，窗内也确实还画着圈。
                lastEscapeAxisStageDirection = null
                space?.clearEscapeRing()
                Log.i(
                    TAG_EDITOR_HOST,
                    "SYSTEM-DETACH: 已离开 ${system.id}（日距=${"%.1f".format(liveDistanceAu)}AU，" +
                        "门槛=${"%.1f".format(departureDetachDistanceAu(system))}AU），" +
                        "行星系层已销毁 $systemReport",
                )
            }
            return
        }
        // 重新回到门槛以内（例：刚抵达新系统、或倒车回来）：撤掉锁存
        if (detachedSystemId == system.id) detachedSystemId = null
        // ---- 主星 / 行星：退出超巡壳 + 穿模刷回 ----
        // 判据统一用**物理半角**（`asin(R/d)`），不用高度：高度门槛对小的天体太松、
        // 对大的太紧，而"天体占满视野"对每个天体都是同一个意思。
        var didSnap = false
        // 本帧刷回的**出处**（BUG-0201）：地形地板刷回与"天体安全壳"刷回是两件事。
        // 旧实现只留一个 `didSnap`，日志便拿"张角最大那颗天体"的名字与高度去打，
        // 于是黑洞 100 km 安全壳被写成「贴到地板 … 地板=100.0m」。
        // 现在两个来源各带自己的天体名与读数，日志不会再指错天体。
        var floorSnapBodyLabel: String? = null
        var floorSnapAltitudeM = Double.POSITIVE_INFINITY
        /**
         * 刷回**之后**的离地高度（米，相对该点接触面）：`holdDistanceM − 半径 − 接触面高`。
         *
         * 与 [floorSnapAltitudeM]（本帧扫掠的**最低点**）并列打出来，是因为两者本来就不同：
         * 前者是"重置到哪"，后者是"这一帧最深到过哪"。只打最低点会让
         * 「贴到地板 … 已重置到地板高度」读起来像"重置没生效"（BUG-0201 第 2 次的读法）。
         * `NaN` = 本帧没有地板刷回。
         */
        var floorSnapTargetAltitudeM = Double.NaN
        var shellSnapBodyLabel: String? = null
        var shellSnapAltitudeM = Double.POSITIVE_INFINITY
        var shellSnapRadiusAu = 0.0
        var maxHalfAngleRad = 0.0
        // **挡住视野的那个天体的中心**：逃逸锥要围绕它判"背对"
        // （多个天体同时干扰时取半角最大的那个 —— 它才是压在脸上的那个）
        var interfererCenterAu: DoubleVec3? = null
        // 本帧接触读数：由 applyProximity 写，下面只读（每次进入函数先清空，
        // 否则离开接触后日志会一直报上一次的天体名）
        contactBodyLabel = null
        contactAltitudeM = 0.0
        contactHalfAngleDegrees = 0f
        // ---- 天体世界视界（负责人 2026-11-19 第 1、2 条）的三个聚合量 ----
        // 声明在 `applyProximity` **之前**：它是局部函数，只能看见它上方声明的变量。
        // 速度上限取所有天体的最小值（同时压在两颗视界里时听最严的）；
        // 视界线只画张角最大的那颗（卫星挂在行星大气里时两圈同名黄线分不清谁是谁）。
        var horizonSpeedCapKmPerSecond = Double.POSITIVE_INFINITY
        var horizonSublevelThisFrame = false
        var horizonRingCenterAu: DoubleVec3? = null
        var horizonRingHalfAngleDeg = 0f
        var horizonRingBodyLabel: String? = null

        // ---- 降落评估的候选天体（负责人 2026-11-19 第 3 条）----
        // 选"离地**最低**、且有解析高度场"的那颗：它才是船正下方要落上去的地面。
        // 用最低高度而不是最大半角，是因为卫星挂在行星大气里时半角更大的是行星，
        // 但船真正贴着的是卫星的山坡。
        var landingCandidateAltitudeM = Double.POSITIVE_INFINITY
        var landingCandidateCenterAu: DoubleVec3? = null
        var landingCandidateTerrain: TerrainHeightField? = null
        var landingCandidateSurfaceRadiusM = 0.0
        var landingCandidateUpUnit: DoubleVec3? = null
        var landingCandidateLabel: String? = null
        // 候选天体的登陆类别：与 label 同源，供 `LandingPermission` 在降落入口给具体拒绝原因
        var landingCandidateBodyClass: LandingBodyClass? = null

        /**
         * 本帧**所有有高度场天体**里离地最低的那个高度（米）。
         *
         * 用途只有一个：判"已经离开地板"，给 `surfaceContactLatched` 做滞回（BUG-0196）。
         * 不用单帧的 `didSnap` 当释放条件 —— 贴地滑行时它会隔帧为假，于是"已离开表面间隙"
         * 每秒打十几次。也不跟 `contactAltitudeM` 混用：那个是**张角最大**的天体，
         * 与"脚下这颗"不一定是同一颗（BUG-0201 的同一个坑）。
         */
        var nearestTerrainAltitudeM = Double.POSITIVE_INFINITY

        /**
         * 处理一个天体：先把跨过退出壳的那一帧收回到壳上，再判刷回 / 退出超巡。
         *
         * 应收回到壳上的理由见 [SurfaceProximity.clampOutsideCruiseShell]：
         * 超巡一帧能走掉整个行星系，不收的话船会先穿进天体再被弹出来。
         *
         * ## 撞停高度：岩质行星走**解析高度场**（2026-11-03 改）
         *
         * 旧实现对所有天体都用 `R + clearance`（`max(0.1% R, 100 km)`）当碰撞面。
         * 地球那个 100 km 地板让最高只能到 79.9° 半角 —— T3（85°）与 T4（5 m）
         * **在数学上不可达**，`TOUCHDOWN_ALTITUDE_M` 从来没有被任何组合根引用过。
         * 现在岩质行星按 `landing-and-terrain.md` §7.2 求真实高度：
         * `离地 = |船位 − 中心| − (表面半径 + heightAt(方向))`，到 5 m 就悬停。
         *
         * 气巨 / 冰巨、恒星与黑洞（P2-B7 / P2-B11）改走**平坦伪高度场**：接触面就是
         * 云顶 / 光球 / **事件视界**那个半径，`heightM` 恒 0，降落判定恒 `READY`。
         * 黑洞的接触面是 `R_s`（`PlanetLanding.centerProfileOf`），与远场吸积阴影 `3 R_s` 分开。
         *
         * @param bodyCenterAu 天体中心（AU，**双精度**：Float 在 1 AU 处 ULP ≈ 9 km）
         * @param radiusAu 最低带半径（AU，与 T2 着色器 / T1 代理同一个数）
         * @param terrain 解析高度场（岩质 = 真实地形，非岩质 = 平坦伪场）；
         *   `null` = 走平均球面路径（只剩"半径非法 / 场还没建"这类防御分支）
         * @param surfaceRadiusM 平均球面半径（米）。[terrain] 非空时与它同一颗球
         * @param horizonEnvelope 这颗天体的世界视界包络（`WorldHorizon.envelopeOf`）；
         *   `null` = 不参与视界规则（主星：光球不可着陆，给它画一圈"世界边界"没有语义）
         * @param label 天体名（只用于接触日志）
         */
        fun applyProximity(
            bodyCenterAu: DoubleVec3,
            radiusAu: Double,
            terrain: TerrainHeightField?,
            surfaceRadiusM: Double,
            horizonEnvelope: WorldHorizon.Envelope?,
            label: String,
            landingClass: LandingBodyClass,
        ) {
            val distanceBefore = distanceAuFrom(cruise, bodyCenterAu)
            var distanceAfter = distanceAuFrom(live, bodyCenterAu)
            val crossedExitShell =
                tier == ThrottleTier.SUPERCRUISE &&
                    CelestialDepthCompression.halfAngleRadOf(radiusAu, distanceBefore) <
                    SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD &&
                    CelestialDepthCompression.halfAngleRadOf(radiusAu, distanceAfter) >=
                    SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD
            if (crossedExitShell) {
                live = SurfaceProximity.clampOutsideCruiseShellDouble(live, bodyCenterAu, radiusAu)
                distanceAfter = distanceAuFrom(live, bodyCenterAu)
            }
            val halfAngle = CelestialDepthCompression.halfAngleRadOf(radiusAu, distanceAfter)
            // 本帧这颗天体的**真实离地高度**（米）：有高度场（岩质 / 非岩质平坦场）走扫掠最小值，
            // 其余（目前只有黑洞）走平均球面。HUD 的「天体」行要的是这个数，
            // 而不是只有撞停那一刻才有的读数（见 BUG-0064）。
            val sample =
                if (terrain != null) {
                    // 扫掠：一帧 3.2 km（200 km/s × 16 ms）比最细地形特征（约 2.5 km）还远，
                    // 单点采样会整座山漏过去（见 SurfaceContact.SWEEP_SAMPLES）
                    SurfaceContact.minimumAlong(
                        fromAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu),
                        toAu = DoubleVec3(live.xAu, live.yAu, live.zAu),
                        bodyCenterAu = bodyCenterAu,
                        surfaceRadiusM = surfaceRadiusM,
                        field = terrain,
                    )
                } else {
                    null
                }
            val altitudeM =
                sample?.altitudeM
                    ?: (CelestialDepthCompression.surfaceAltitudeAu(distanceAfter, radiusAu) *
                        SurfaceProximity.METERS_PER_AU)
            if (sample != null) {
                // 地板滞回的释放判据（见 `nearestTerrainAltitudeM` 的说明）
                if (sample.altitudeM < nearestTerrainAltitudeM) {
                    nearestTerrainAltitudeM = sample.altitudeM
                }
            }
            if (halfAngle > maxHalfAngleRad) {
                maxHalfAngleRad = halfAngle
                interfererCenterAu = bodyCenterAu
                contactBodyLabel = label
                contactAltitudeM = altitudeM
            }
            // ---- 天体世界视界（负责人 2026-11-19 第 1、2 条）----
            // 三条推论都在 `WorldHorizon` 里，这里只做"在多颗天体之间取最紧的那个"：
            // 速度上限取最小值（同时压在两颗天体的视界里时听最严的），视界线只画张角最大的
            // （卫星挂在行星大气里时两圈同名黄线会分不清谁是谁）。
            // ---- 降落评估的候选（负责人 2026-11-19 第 3 条）----
            // 只在"有解析高度场"的天体里挑最低离地的那颗（岩质 = 真实地形，
            // 气巨 / 恒星 = 平坦伪场；黑洞没有场，不参与）。方向按 (船位 − 球心) 归一，
            // 与 `SurfaceContact.sample` 同一套约定（那边也是"方向从球心指出"）。
            if (sample != null && terrain != null && sample.altitudeM < landingCandidateAltitudeM) {
                val dx = live.xAu - bodyCenterAu.x
                val dy = live.yAu - bodyCenterAu.y
                val dz = live.zAu - bodyCenterAu.z
                landingCandidateAltitudeM = sample.altitudeM
                landingCandidateCenterAu = bodyCenterAu
                landingCandidateTerrain = terrain
                landingCandidateSurfaceRadiusM = surfaceRadiusM
                landingCandidateUpUnit = DoubleVec3(dx, dy, dz).normalized()
                landingCandidateLabel = label
                landingCandidateBodyClass = landingClass
            }
            if (horizonEnvelope != null) {
                val speedCap = WorldHorizon.speedCapKmPerSecond(altitudeM, horizonEnvelope.horizonAltitudeM)
                if (speedCap < horizonSpeedCapKmPerSecond) horizonSpeedCapKmPerSecond = speedCap
                if (WorldHorizon.forcesSublevelAt(altitudeM, horizonEnvelope.horizonAltitudeM)) {
                    horizonSublevelThisFrame = true
                }
                val ringDistanceM = distanceAfter * SurfaceProximity.METERS_PER_AU
                val ringHalfAngle =
                    WorldHorizon.ringHalfAngleDegrees(
                        horizonEnvelope.horizonRadiusM,
                        ringDistanceM,
                    )
                // 三道闸：①玩家设置里没有关掉视界圈（只关画线，限速/退巡航不受影响）；
                // ②眼已飞出视界球面（站在壳里看不到壳的边界，这是"表面看不见、
                // 飞出 1.2 × 大气层高度才看到"的唯一判据）；③这一圈在天上够大
                // （远处每颗行星前不多画一个亮点）。
                val ringDrawable =
                    horizonRingSettings.ringVisible &&
                        WorldHorizon.shouldDrawRing(ringHalfAngle, horizonRingVisible) &&
                        WorldHorizon.eyeOutsideHorizonShell(horizonEnvelope.horizonRadiusM, ringDistanceM)
                if (ringDrawable && ringHalfAngle > horizonRingHalfAngleDeg) {
                    horizonRingHalfAngleDeg = ringHalfAngle
                    horizonRingCenterAu = bodyCenterAu
                    horizonRingBodyLabel = label
                }
            }
            if (sample != null && terrain != null) {
                // 飞行模式 100 m 地板（用户 2026-11-19）：贴到地板就重置回地板高度、不锁存。
                // 5 m 那一档属于降落模式（尚未实现，见 `SurfaceContactMode.LANDING`）。
                // **爬升时不能刷回**：扫掠从本帧起点开始采样，停在 100 m 抬头起飞会让
                // "最小高度 ≤ 地板"每帧成立，把爬升整帧撤销（BUG-0194）。
                val endSample =
                    SurfaceContact.sample(
                        shipAu = DoubleVec3(live.xAu, live.yAu, live.zAu),
                        bodyCenterAu = bodyCenterAu,
                        surfaceRadiusM = surfaceRadiusM,
                        field = terrain,
                    )
                val startSample =
                    SurfaceContact.sample(
                        shipAu = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu),
                        bodyCenterAu = bodyCenterAu,
                        surfaceRadiusM = surfaceRadiusM,
                        field = terrain,
                    )
                // 接触 / 穿模读数（1 Hz，STATE）：不论刷不刷回都写。
                // 为什么不能只在刷回时打（旧版只有 `GATE FLOOR_RESET`）：正常飞行时它静默，
                // 于是"船离接触面多高、有没有穿进地形"在日志里完全不可见，只能靠截图猜。
                // 高度都相对**该点接触面**（水下按海面 0 m，与 `surface where` 同口径）：
                // 负数即穿入地形，`地板余量` 是离飞行地板还有多少米（负数 = 已在地板之下）。
                //
                // **只对近处天体打**：这段循环遍历系内全部 15 颗天体，远的那几颗"离地"
                // 是 10¹² m 量级（几十 AU），打出来既没意义又会把 1 Hz 的节流名额占掉，
                // 于是贴地那颗的读数反而漏掉（2026-11-25 实测：1 Hz 行全是鸟神星 / 阋神星）。
                if (sample.altitudeM < SURFACE_CONTACT_PROBE_MAX_ALTITUDE_M) {
                    // TRACE-PROBE(P21)：接触 / 穿模读数，见 docs/design/flight-trace.md §4
                    FlightTrace.lineThrottled(
                        key = "surface.contact",
                        intervalSeconds = 1.0,
                        channel = TraceChannel.STATE,
                    ) {
                        // 整串加括号再 format：`"a" + "b".format(...)` 只格式化后半段，
                        // 前半段的 `%.2f` 会原样打出来（BUG-0195 的同一个坑）
                        (
                            "贴地·接触 天体=$label 扫掠最低=%.2fm 起点=%.2fm 终点=%.2fm" +
                                " 穿地=%.2fm 地板=%.1fm 地板余量=%.1fm 模式=%s"
                            ).format(
                            Locale.US,
                            sample.altitudeM,
                            startSample.altitudeM,
                            endSample.altitudeM,
                            maxOf(0.0, -endSample.altitudeM),
                            surfaceMode.floorAltitudeM,
                            endSample.altitudeM - surfaceMode.floorAltitudeM,
                            surfaceMode.name,
                        )
                    }
                }
                if (SurfaceContact.needsFloorReset(
                        minimumAltitudeM = sample.altitudeM,
                        startAltitudeM = startSample.altitudeM,
                        endAltitudeM = endSample.altitudeM,
                        floorAltitudeM = surfaceMode.floorAltitudeM,
                    )
                ) {
                    // 全流程证据：地板刷回是"起飞被钉住"的现场唯一读数（BUG-0194）。
                    // **节流到 1 Hz**：卡死时这条每帧都成立，不节流会一秒钟刷十几行，
                    // 把 logcat 环形缓冲冲掉（2026-11-25 实测 3.5 分钟 2 332 行）。
                    FlightTrace.gateThrottled("FLOOR_RESET", true, key = "floor.reset.gate", intervalSeconds = 1.0) {
                        "天体=$label min=%.2fm start=%.2fm end=%.2fm floor=%.1fm 模式=%s"
                            .format(
                                Locale.US,
                                sample.altitudeM,
                                startSample.altitudeM,
                                endSample.altitudeM,
                                surfaceMode.floorAltitudeM,
                                surfaceMode.name,
                            )
                    }
                    FlightTrace.lineThrottled(
                        key = "floor.reset.session",
                        intervalSeconds = 1.0,
                        channel = TraceChannel.STATE,
                    ) {
                        "地板刷回 天体=$label min=%.2fm end=%.2fm floor=%.1fm 模式=%s"
                            .format(
                                Locale.US,
                                sample.altitudeM,
                                endSample.altitudeM,
                                surfaceMode.floorAltitudeM,
                                surfaceMode.name,
                            )
                    }
                    // 船**当前**方向（天体坐标）：刷回要同时保证"船正下方"也在地板之上，
                    // 否则船停在一座山旁边时，按扫掠最低点算出来的刷回距离仍然让船陷在山里。
                    val shipDirectionUnit = endSample.directionUnit
                    val holdDistanceM =
                        SurfaceContact.holdDistanceM(
                            sample = sample,
                            surfaceRadiusM = surfaceRadiusM,
                            field = terrain,
                            floorAltitudeM = surfaceMode.floorAltitudeM,
                            shipDirectionUnit = shipDirectionUnit,
                        )
                    live =
                        SurfaceProximity.snapToDistanceAu(
                            cruise = live,
                            bodyLocalAu = bodyCenterAu,
                            targetDistanceAu = holdDistanceM / SurfaceProximity.METERS_PER_AU,
                        )
                    didSnap = true
                    floorSnapBodyLabel = label
                    floorSnapAltitudeM = sample.altitudeM
                    // 重置后实际会停在哪：`holdDistanceM` 是球心距，减掉半径与该方向的接触面高
                    floorSnapTargetAltitudeM =
                        holdDistanceM - surfaceRadiusM - terrain.contactHeightM(shipDirectionUnit)
                } else if (surfaceApproach.phase == SurfacePhase.TAKEOFF &&
                    endSample.altitudeM < surfaceMode.floorAltitudeM + FLOOR_TAKEOFF_PROBE_MARGIN_M
                ) {
                    // 全流程证据：起飞剖面贴着地板走时**不刷回**是 BUG-0194 的修复点。
                    // 只在 "起飞段 + 终点仍在地板附近" 时写（1 Hz），用来区分
                    // "真的在爬升"与"被每帧按回地板"。
                    FlightTrace.gate("FLOOR_RESET", false) {
                        (
                            "天体=$label min=%.2fm start=%.2fm end=%.2fm floor=%.1fm 模式=%s" +
                                "（起飞段未刷回）"
                            ).format(
                            Locale.US,
                            sample.altitudeM,
                            startSample.altitudeM,
                            endSample.altitudeM,
                            surfaceMode.floorAltitudeM,
                            surfaceMode.name,
                        )
                    }
                    FlightTrace.lineThrottled(
                        key = "floor.takeoff.session",
                        intervalSeconds = 1.0,
                        channel = TraceChannel.STATE,
                    ) {
                        "起飞地板复查 天体=$label start=%.2fm end=%.2fm floor=%.1fm → 不刷回"
                            .format(
                                Locale.US,
                                startSample.altitudeM,
                                endSample.altitudeM,
                                surfaceMode.floorAltitudeM,
                            )
                    }
                }
            } else if (terrain == null) {
                // 没有高度场的天体（目前只剩"半径非法 / 还没建场"这类防御分支）：没有"地板"，只有"别进安全壳"。
                // **必须用带位移的判据**（BUG-0201）：`shouldSnapToSurface` 是 `<= 壳`，
                // 刷回到壳面之后下一帧恰好 `== 壳` 仍成立 ⇒ 每帧刷回 + 每帧 `haltForwardSpeed`
                // ⇒ 速度钉在 2.6 km/s、`贴到地板` 每秒刷十几行。
                // 新判据只问"本帧结束时还在壳里吗"，停在壳面上不刷。
                val endAltitudeAu = CelestialDepthCompression.surfaceAltitudeAu(distanceAfter, radiusAu)
                if (SurfaceProximity.shouldSnapToClearanceShell(endAltitudeAu, radiusAu)) {
                    live = SurfaceProximity.snapOutsideBodyDouble(live, bodyCenterAu, radiusAu)
                    didSnap = true
                    shellSnapBodyLabel = label
                    shellSnapAltitudeM = endAltitudeAu * SurfaceProximity.METERS_PER_AU
                    shellSnapRadiusAu = radiusAu
                }
            }
        }

        // 分段埋点：这一段是"贴表面时一帧 3 秒"的头号嫌疑（解析高度场扫掠），
        // 单列一片才能和下面重建天体几何分开量（见 `FRAME:` 的明细）
        perfTrace("ST/cruiseProximity") {
            // 中心天体（P2-B7 / P2-B11）：恒星 / 中子星 / 白矮星给平坦伪高度场，接触面 = 光球半径；
            // 黑洞同样给平坦伪场，接触面 = **事件视界 `R_s`**（2026-11-30 拍板"透镜天穹 + 纯黑地面"）。
            // 远场画出来的吸积阴影仍是 `3 R_s`（`centerRadiusSolar`），两个半径各用各的。
            val centerProfile =
                PlanetLanding.centerProfileOf(system.centerKind, system.centerMassSolar)
            applyProximity(
                DoubleVec3.ZERO,
                centerRadiusAu,
                terrain = centerProfile?.let { centerTerrainFieldOf(system, it.surfaceRadiusM) },
                surfaceRadiusM = centerProfile?.surfaceRadiusM ?: 0.0,
                horizonEnvelope = null,
                // 显示名（与 `systemBodyList()` / 航点标签同一份）：中心天体作为航线航点时，
                // `LandingTargetGuard` 要拿它跟导航目标比，用 `centerLabel`（"黑洞" / "恒星"）
                // 会永远比不中（BUG-0178 根因 2 的同型）。
                label = VirtualDesignation.centerNameOf(system, starDir),
                landingClass = PlanetLanding.landingClassOfCenter(system.centerKind),
            )
            system.planets.forEachIndexed { index, planet ->
                val center = planetCenters.getOrNull(index) ?: return@forEachIndexed
                val field = terrainFieldOf(planet)
                applyProximity(
                    bodyCenterAu = center,
                    radiusAu = PlanetLanding.surfaceRadiusAuOf(planet),
                    terrain = field,
                    surfaceRadiusM = PlanetLanding.profileOf(planet).surfaceRadiusM,
                    horizonEnvelope = PlanetLanding.horizonEnvelopeOf(planet),
                    // 同上：生成行星系的原始名是 `"<系统 id> b"`，航点用的是显示名 `…-b`。
                    label = VirtualDesignation.planetNameOf(system, planet, index, starDir),
                    landingClass = PlanetLanding.landingClassOf(planet),
                )
            }
            // 卫星：与行星走同一条判据（半角退出壳 + 解析高度场刷回）。
            // 卫星一律是固体，所以 `terrain` 恒非空 —— 贴到月球表面时用的是真实高度，
            // 而不是"平均球面 + 间隙"（后者会把 8.7 km 的山峰当成平地穿过去）。
            moonEntries.forEach { (moon, center) ->
                val profile = PlanetLanding.profileOf(system.id, moon)
                applyProximity(
                    bodyCenterAu = center,
                    radiusAu = PlanetLanding.surfaceRadiusAuOf(system.id, moon),
                    terrain = terrainFieldOf(system.id, moon),
                    surfaceRadiusM = profile.surfaceRadiusM,
                    horizonEnvelope = PlanetLanding.horizonEnvelopeOf(system.id, moon),
                    label = moon.name,
                    landingClass = PlanetLanding.landingClassOf(system.id, moon),
                )
            }
            // ---- 视界内的速度上限（正负前进 + 侧移一起夹）----
            if (horizonSpeedCapKmPerSecond.isFinite()) {
                val magnitudeBefore = session.state.value.velocity.magnitude()
                session.clampSpeedKmPerSecond(horizonSpeedCapKmPerSecond)
                val magnitudeAfter = session.state.value.velocity.magnitude()
                if (magnitudeAfter + 1e-6 < magnitudeBefore && !horizonSpeedCapLogged) {
                    horizonSpeedCapLogged = true
                    Log.i(
                        TAG_EDITOR_HOST,
                        "WORLD-HORIZON: 进入天体世界视界，限速 ${"%.3f".format(magnitudeBefore)} → " +
                            "${"%.3f".format(magnitudeAfter)} km/s（上限=${"%.3f".format(horizonSpeedCapKmPerSecond)} km/s）",
                    )
                }
            } else if (horizonSpeedCapLogged) {
                horizonSpeedCapLogged = false
                Log.i(TAG_EDITOR_HOST, "WORLD-HORIZON: 飞出天体世界视界，限速解除")
            }
            // ---- 视界线（画在张角最大的那颗天体上）----
            val ringCenter = horizonRingCenterAu
            if (ringCenter != null) {
                val skyAxis =
                    SystemSkyFromCruise.stageDirectionOf(
                        localDirection =
                            Vec3(
                                (ringCenter.x - live.xAu).toFloat(),
                                (ringCenter.y - live.yAu).toFloat(),
                                (ringCenter.z - live.zAu).toFloat(),
                            ),
                        starStageDirection = starDir,
                    )
                // 天球方向 → 画圈用的世界（Stage）方向，见 `ringWorldAxis` 的说明（BUG-0145）
                space?.showWorldHorizonRing(
                    ringWorldAxis(state.skyRotation, skyAxis, awayFromBody = false),
                    horizonRingHalfAngleDeg,
                )
                if (!horizonRingVisible) {
                    Log.i(
                        TAG_EDITOR_HOST,
                        "WORLD-HORIZON: 视界线亮起 天体=${horizonRingBodyLabel ?: "?"} " +
                            "角半径=${"%.2f".format(horizonRingHalfAngleDeg)}°（已飞出视界球面，圈贴在天体轮廓外侧）",
                    )
                }
                horizonRingVisible = true
            } else if (horizonRingVisible) {
                space?.clearWorldHorizonRing()
                horizonRingVisible = false
                Log.i(TAG_EDITOR_HOST, "WORLD-HORIZON: 视界线收起（眼在视界球内，或角半径不足 0.5°）")
            }
            // 本帧聚合结果直接留给下面的强制亚光速闸门读（不需要第二遍赋值）
        }
        // ---- 降落：地表接近（由驾驶台「降落」按钮 / `landing start` 开启 `SurfaceApproach`）----
        // 航线先推进（只发意图 / 开始降落 / 起飞，**不改船位**），再由接近流程落成本帧船位；
        // 这样"停靠当帧起飞"不会多等一帧。
        advanceRoute(deltaSeconds)
        // 顺序很关键：先把阶段推进（可能沿径向 / 切向摆位），再做评估 —— 这样本帧的盘面 / 读数
        // 描述的是**接近之后**的位置，界面上不会出现"读数还停在上一帧高度"的滞后。
        if (landingDescentActive) live = advanceSurfaceApproach(live, deltaSeconds)
        updateLandingAssessment(
            bodyCenterAu = landingCandidateCenterAu,
            terrain = landingCandidateTerrain,
            surfaceRadiusM = landingCandidateSurfaceRadiusM,
            upUnit = landingCandidateUpUnit,
            bodyClass = landingCandidateBodyClass,
            altitudeM = landingCandidateAltitudeM,
            label = landingCandidateLabel,
        )
        // 停靠恢复第二步（`P4-D6d-2`）：目标天体刚被上面的评估填上，同一帧推到 DOCKED，
        // 下一帧起与"正常降落到位"走完全同一条路径（不会再被 100 m 地板顶起来）。
        if (restoreDockedPending) advanceRestoreDocked(deltaSeconds)
        systemCruise = live
        // 面板「天体」行的次读数：本帧张角最大的那个天体（与干扰判据同一个数）
        contactHalfAngleDegrees = Math.toDegrees(maxHalfAngleRad).toFloat()
        // ---- 逃逸锥：背对挡住视野的那个天体时放行升档（2026-11-03 产品要求）----
        // 半角用 `live`（钳制 / 刷回之后的），否则贴着表面的那一帧会算出"其实还很远"。
        val interferenceActive = SurfaceProximity.shouldForceSublight(maxHalfAngleRad)
        // 船头必须换算到**系内局部**再点积（`escapeConeDot` 的另一半是"船位 − 天体中心"）。
        // 直接拿天球船头点积是跨坐标系比较：实测面向行星却判成"背对"，
        // 圈亮与升档放行全反了（BUG-0018）。换算走 `escapeConeDotFromSkyHeading`，
        // 与画圈用的 `stageDirectionOf` 互为逆 —— 两者不可能再各算一套。
        val escapeDot =
            if (interfererCenterAu != null) {
                SurfaceProximity.escapeConeDotFromSkyHeading(
                    skyHeading = state.headingDirection(),
                    starStageDirection = starDir,
                    shipAu = DoubleVec3(live.xAu, live.yAu, live.zAu),
                    bodyCenterAu = interfererCenterAu,
                )
            } else {
                Double.NEGATIVE_INFINITY
            }
        val escapeCone = interferenceActive && SurfaceProximity.isInEscapeCone(escapeDot)
        session.setSurfaceInterference(interferenceActive, escapeCone)
        // ---- 干扰范围黄色虚线圈：背离最近天体方向的 60° 全角锥边界 ----
        val center = interfererCenterAu
        if (interferenceActive && center != null) {
            // 轴向先算一次给两个消费者：画圈与 `face escape` 调试指令必须同源
            val escapeAxis =
                SystemSkyFromCruise.stageDirectionOf(
                    localDirection =
                        Vec3(
                            (live.xAu - center.x).toFloat(),
                            (live.yAu - center.y).toFloat(),
                            (live.zAu - center.z).toFloat(),
                        ),
                    starStageDirection = starDir,
                )
            lastEscapeAxisStageDirection = escapeAxis
            space?.showEscapeRing(
                // 天球方向 → 画圈用的世界（Stage）方向，见 `ringWorldAxis`（BUG-0145）
                axis = ringWorldAxis(state.skyRotation, escapeAxis, awayFromBody = true),
                halfAngleDegrees = (SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG / 2.0).toFloat(),
                aligned = escapeCone,
            )
        } else {
            lastEscapeAxisStageDirection = null
            space?.clearEscapeRing()
        }
        if (escapeCone != escapeConeLatched && interferenceActive) {
            escapeConeLatched = escapeCone
            Log.i(
                TAG_EDITOR_HOST,
                if (escapeCone) {
                    "SURFACE-GATE: 背对天体，进入逃逸锥（船头·背离=${"%.2f".format(escapeDot)} " +
                        "锥角=${"%.1f".format(SurfaceProximity.ESCAPE_CONE_FULL_ANGLE_DEG)}°）" +
                        "升档放行"
                } else {
                    "SURFACE-GATE: 离开逃逸锥（船头·背离=${"%.2f".format(escapeDot)}），升档重新锁住"
                },
            )
        }
        // ---- 升档锁：按本帧**最大**物理半角判，并锁存到解锁角 ----
        val nearestAltitudeAu = nearestSurfaceAltitudeAu(live, system, centerRadiusAu)
        val upshiftLockedNow = SurfaceProximity.blocksUpshift(maxHalfAngleRad, upshiftLockLatched)
        // **放行口用"不分干扰内外"的锥**（BUG-0192，2026-11-25）：
        // 锁存要一直到半角 ≤ 60° 才解，而"干扰"只到 72.5°。中间 60–72.5° 是死区：
        // 那里 `escapeCone`（= 干扰内 && 锥内）恒为 false，于是**朝外也升不了档**，
        // 只能 191 km/s 从 72.5° 爬到 60°（≈380 s）。实测太阳 65.7° 时卡在亚光速，
        // 180 s 后航线判"航点不可达"。锥的几何与上面画圈那一份同源（同一个 `escapeDot`），
        // 锁存状态仍按 [SurfaceProximity.blocksUpshift] 记（回滞不因转身被重置）。
        val escapeConeForUpshift = SurfaceProximity.isInEscapeCone(escapeDot)
        session.setUpshiftLocked(
            SurfaceProximity.upshiftLockedThisFrame(
                halfAngleRad = maxHalfAngleRad,
                latched = upshiftLockLatched,
                escapeCone = escapeConeForUpshift,
            ) || departureDetourActive,
        )
        if (upshiftLockedNow != upshiftLockLatched) {
            upshiftLockLatched = upshiftLockedNow
            if (upshiftLockedNow) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 进入天体干扰范围，升档已锁" +
                        "（天体半角=${"%.2f".format(Math.toDegrees(maxHalfAngleRad))}° " +
                        "离表面=${"%.6f".format(nearestAltitudeAu)}AU " +
                        "退出角=${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}° " +
                        "解锁角=${"%.1f".format(SurfaceProximity.CRUISE_REARM_HALF_ANGLE_DEG)}°" +
                        (if (escapeCone) "，已背对天体 → 升档放行" else "") + "）",
                )
            } else {
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 已飞出天体干扰范围，升档恢复" +
                        "（天体半角=${"%.2f".format(Math.toDegrees(maxHalfAngleRad))}° " +
                        "离表面=${"%.6f".format(nearestAltitudeAu)}AU）",
                )
            }
        }
        // 干扰成立 → 任何高于亚光速的档都压下来（含 JUMP_*）。
        // 旧条件 `tier == SUPERCRUISE` 会让"升到行星系跃迁后再撞恒星"整段空转，
        // 见 SurfaceProximity.shouldApplyForcedSublight 与 BUG-0017。
        // **逃逸锥内不压档**（否则刚升上去就被同一帧打回来）；触地刷回照旧压 ——
        // 但只在**没有背对天体**时压：贴着地表却已经掉头朝外，玩家是在起飞，
        // 这时每帧压回亚光速会让船永远离不开地面（见下面的 halt 闸门）。
        val forceSublight =
            SurfaceProximity.shouldForceSublightInCone(interferenceActive, escapeCone) ||
                (didSnap && !escapeCone) ||
                // 天体世界视界：这是**无条件**的硬边界（先于逃逸锥），大气层里没有"背对就能巡航"这一说
                horizonSublevelThisFrame
        if (SurfaceProximity.shouldApplyForcedSublight(
                interferenceActive = forceSublight,
                alreadySublight = tier == ThrottleTier.SUBLIGHT,
            )
        ) {
            val tierBefore = tier
            // 跃迁充能 / 途中：先中止时间线，否则档位被压下后 warp 仍认为自己在飞，
            // 下一帧又会按跃迁速度积分（或卡在倒计时窗口里）。
            val abortedWarp =
                if (session.warp.isInTransit || session.warp.isChargingUp) {
                    session.abortWarp()
                } else {
                    false
                }
            session.setTier(ThrottleTier.SUBLIGHT)
            // 原因必须写清（BUG-0201）：旧文案无条件写"受到天体干扰（门槛=72.5°）"，
            // 于是黑洞旁半角 30.5° 的那一帧也这么写，读日志的人会以为干扰判据坏了。
            val gateReason =
                when {
                    SurfaceProximity.shouldForceSublightInCone(interferenceActive, escapeCone) -> "天体干扰"
                    floorSnapBodyLabel != null -> "贴到地形地板"
                    shellSnapBodyLabel != null -> "天体安全壳刷回"
                    horizonSublevelThisFrame -> "进入天体世界视界"
                    else -> "?"
                }
            Log.i(
                TAG_EDITOR_HOST,
                "SURFACE-GATE: 强制退出${tierBefore.titleZh} → 亚光速" +
                    "（原因=$gateReason 天体半角=${"%.2f".format(Math.toDegrees(maxHalfAngleRad))}° " +
                    "门槛=${"%.1f".format(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG)}°" +
                    (if (abortedWarp) "，已中止跃迁" else "") +
                    (if (horizonSublevelThisFrame) "，进入天体世界视界" else "") +
                    "）",
            )
        }
        // 刷回之后**先前进速度归零**：不清零的话满杆推力下一帧又会把船按 200 km/s
        // 推向地表 —— 每帧刷回一次，观感是"贴着地面磨"。
        // 两类刷回都要清零：地形地板（100 m）与无高度场天体的安全壳（100 km）都是"撞停"。
        if (didSnap) {
            session.haltForwardSpeed()
        }
        // ---- 地形地板：锁存 + 每次进入只报一行（BUG-0196 / BUG-0201）----
        // 只有**真贴到地形地板**才走这一段；黑洞的安全壳刷回在下面单独报，
        // 不许再拿"张角最大那颗天体"的名字与高度冒充"贴到地板"。
        if (floorSnapBodyLabel != null) {
            val floorBodyLabel = floorSnapBodyLabel
            // **锁存只属于降落模式**（2026-11-19 产品口径）：飞行模式贴到地板就重置高度再继续飞。
            val nextLatched =
                if (surfaceMode.latchesOnFloor) {
                    LandingHold.nextLatched(
                        latched = landedLatched,
                        touchedDown = true,
                        escapeConeAligned = escapeCone,
                        leverPosition = session.throttleLever(),
                    )
                } else {
                    false
                }
            landedLatched = nextLatched
            // 起飞：降落锁存被解除（背对天体 + 杆位过起飞线）→ 切回飞行模式，
            // 地板回到 100 m，否则船会被 5 m 地板钉在地面上再也飞不出去。
            if (surfaceMode == SurfaceContactMode.LANDING && !nextLatched && !landingDescentActive) {
                enterSurfaceMode(SurfaceContactMode.FLIGHT, "背对天体推杆起飞")
                Log.i(TAG_EDITOR_HOST, "LANDING: 起飞，切回飞行模式（地板=${surfaceMode.floorAltitudeM}m）")
            }
            if (!surfaceContactLatched) {
                surfaceContactLatched = true
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 贴到地板 天体=${floorBodyLabel ?: "?"} " +
                        "扫掠最低=${"%.2f".format(floorSnapAltitudeM)}m " +
                        // 与"扫掠最低"并列，读的人才知道重置到底把船放到了哪（BUG-0201 第 2 次）
                        "重置后=${"%.2f".format(floorSnapTargetAltitudeM)}m " +
                        "地板=${"%.1f".format(surfaceMode.floorAltitudeM)}m " +
                        "模式=${surfaceMode.name}" +
                        if (surfaceMode.latchesOnFloor) {
                            "（锁存，起飞需背对天体且杆位≥${"%.2f".format(LandingHold.TAKEOFF_LEVER)}）"
                        } else {
                            "（已重置到地板高度，前进速度归零，可继续飞）"
                        },
                )
            }
            if (nextLatched && landedBodyLabel != floorBodyLabel) {
                landedBodyLabel = floorBodyLabel
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 已着陆 天体=${floorBodyLabel ?: "?"} " +
                        "离地=${"%.1f".format(floorSnapAltitudeM)}m " +
                        "起飞条件=背对天体且杆位≥${"%.2f".format(LandingHold.TAKEOFF_LEVER)}" +
                        "（当前杆位=${formatFixed(session.throttleLever())}）",
                )
            }
        } else if (surfaceContactLatched &&
            !forceSublight &&
            nearestTerrainAltitudeM > surfaceMode.floorAltitudeM + FLOOR_CONTACT_RELEASE_MARGIN_M
        ) {
            // 离开间隙且已退出强制亚光速航程：解除锁存，下一次接触还能再报一次。
            // 释放判据用**脚下离地高度**而不是"本帧有没有刷回"：贴地掠飞时刷回隔帧为真，
            // 用 didSnap 当释放条件会让"已离开表面间隙"每秒刷十几次（BUG-0196 的第二个出口）。
            surfaceContactLatched = false
            landedLatched = false
            landedBodyLabel = null
            Log.i(TAG_EDITOR_HOST, "SURFACE-GATE: 已离开表面间隙，恢复推进")
        }
        // ---- 无高度场天体的安全壳刷回（目前只有黑洞）：1 Hz 读数，不进地板锁存 ----
        // 它没有"地板"（没有地形），钳位距离是 `R + max(0.1%R, 100 km)`，与 100 m 地板无关。
        if (shellSnapBodyLabel != null) {
            val nowNanos = System.nanoTime()
            if (nowNanos - shellSnapLogNanos >= SHELL_SNAP_LOG_INTERVAL_NANOS) {
                shellSnapLogNanos = nowNanos
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 安全壳刷回 天体=${shellSnapBodyLabel ?: "?"} " +
                        "离面=${"%.2f".format(shellSnapAltitudeM)}m " +
                        "壳面=${"%.1f".format(SurfaceProximity.clearanceAu(shellSnapRadiusAu) * SurfaceProximity.METERS_PER_AU)}m " +
                        "（无地表，只钳位不落地）",
                )
            }
        }
        val liveDistance = live.distanceToStarAu()
        val bodies =
            perfTrace("ST/cruiseSkyBodies") {
                // `sun phase` 覆盖放在这里（而不是各个消费点）：这一份表同时喂给天球、
                // 大气穹顶、舱内光与 T3 地形几何（`surfaceBandGeometryOf` 取的 `body` 就是它），
                // 只在这一处改，四者不会各画各的太阳。
                //
                // **天顶必须换成天球系**再传（BUG-0149 根因 C 的同一族）：`sunDirectionStage`
                // 的约定是**天球系**（与 `direction` 同一个系），而天顶是**天体固定系**的子点方向。
                // 直接把后者写进前者，到站船头 `(0,0,-1)` 时太阳的经度会差 180° ——
                // 取证用 `sun phase 90` 会把太阳放到"子点对跖点的正上方"，
                // T3 的 `太阳·地法线` 读到 ≈0 而不是 1。
                //
                // 天顶的优先级：**T3 实际用的锚点** > 调试摆位给的点（BUG-0150 复发：
                // 冷启恢复停靠态时那条摆位路径没跑过，`landingSunZenithBody` 还是初值
                // `(0,0,−1)`，实测 `sun phase 45` 被算成仰角 −48.9°）。
                SurfaceSunPhase.overrideSunElevation(
                    SystemSkyFromCruise.bodiesOf(system, live, starDir),
                    landingSunPhaseDeg,
                    surfaceBands.bodyFrameOf(starDir)
                        .toSky(SurfaceSunPhase.zenithOf(terrainSunZenithBody, landingSunZenithBody))
                        .toVec3(),
                ).also { arrivedBodies = it }
            }
        perfTrace("ST/cruiseSkyUpdate") {
            space?.updateCruiseSkyBodies(
                bodies = bodies,
                centerRadiusAu = centerRadiusAu,
                centerDistanceAu = liveDistance,
                arrivalDistanceAu = arrivalAu,
                system = system,
                cruise = live,
            )
        }
        // 天球这一帧已经按新姿态摆过 ⇒ 上一帧登记的 `face window` 对准现在可以实测了
        verifyPendingFaceAlignment()
        space?.setCenterBodyVisible(true)
        // 中央恒星的眩光（视觉适应）已经由 `PortholeSpace` 在同一个入口里驱动
        // （`showSkyBodies` / `updateCruiseSkyBodies`，方向与颜色取这一帧画出来的那颗星）——
        // 这里不再算第二遍：两套数据源画同一件事必然错位（BUG-0057），
        // 而且旧写法只覆盖巡航路径，到站快照 / 调试摆位的恒星不发光（2026-11-26 负责人报）。
        // ---- 舱内平行光（阶段 A）：窗外那颗主星在舱内投下真实光照 ----
        // 方向复用 `starDir`（`SystemSkyFromCruise.bodiesOf` 输入的同一个方向），
        // 强度 / 颜色按中心天体光度、色温与船距算。
        //
        // **只有恒星才开灯**：行星 / 黑洞没有可观光通量（反射光在 3D 预算里忽略），
        // 这种情况下窗框退回 `emissive` 兜底，比"被行星照亮"更符合直觉（KB：舱内亮度不随暗天体变化）。
        val hasStarCenter = system.centerKind == SystemCenterKind.STAR
        perfTrace("ST/cruiseLight") {
            updateSystemLight(
                system = system,
                starStageDirection = if (hasStarCenter) starDir else null,
                distanceAu = liveDistance,
            )
        }
        perfTrace("ST/cruiseSurfaceBand") {
            advanceSurfaceShellBand(bodies, live, system, deltaSeconds.toDouble())
        }
        // 窗外画面 + 船位探针（1 Hz）。放在带推进**之后**：读到的归属是这一帧真正生效的那一份，
        // 放在之前会打出"上一帧的归属 + 这一帧的船位"（差一帧就足以误判"带=关但窗面在画"）。
        // TRACE-PROBE(P20)：`窗外·归属` + `船位` 合成一行，见 docs/design/flight-trace.md §4
        probeSurfaceFrame()
        // 行星轨道线：按**船位 + 半长轴**投影，与窗外行星同源 ⇒ 线永远穿过行星。
        // 重建判据是"视角变化量"而不是"锁定变了没有"（`OrbitRingRefreshGate`）：
        // 船在超巡时轨道线整体形状会变，只比锁定会让线停在旧船位上。
        //
        // 锁定的行星那条换亮一档 + 粗一档（`orbitRingStyleOf`），其余保持背景亮度。
        // 星体目标只在本系内才有意义，所以这里读 `warpTarget()` 的**行星**那一种：
        // 锁定恒星 / 上层结构时轨道线一律走普通样式。
        val lockedPlanetName =
            session.warpTarget()
                ?.takeIf { it.kind.isPlanetLike }
                ?.name
        perfTrace("ST/cruiseOrbitRings") {
            refreshOrbitRings(
                system = system,
                cruise = live,
                starStageDirection = starDir,
                lockedPlanetName = lockedPlanetName,
            )
        }
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, liveDistance))
    }

    /**
     * 飞出这个行星系的判据：到主星距离超过最外轨道 4 倍（下限
     * [com.spacetraveler.navigation.SystemDeparture.MIN_DETACH_DISTANCE_AU]）。
     *
     * ## 为什么是"最外轨道 × 4"
     *
     * 到那里时最外轨道的角径只有几角秒（30 AU 的轨道在 120 AU 处约 14°→ 3.5°，
     * 而最内轨道早已是亚像素），恒星本身也只剩一个点。继续每帧投影 8 条轨道线
     * 既看不见又按 `replaceWithMeshModel` 的顶点线性成本收费（BUG-0065）。
     *
     * ## 为什么还要下限 100 AU
     *
     * 紧致行星系（只有 0.05–1 AU 的轨道，红矮星系统很常见）的 4 倍只有 4 AU，
     * 而超巡一帧就能走掉 4 AU —— 会在"还能清楚看到行星"的距离上突然撤场景。
     * 100 AU 这个地板保证撤场景那一刻画面里确实已经什么都没有。
     *
     * @param system 当前驻留的行星系
     * @return 撤下窗外内容的日距门槛（AU，`> 0`）
     */
    private fun departureDetachDistanceAu(system: com.spacetraveler.universe.PlanetarySystem): Double =
        SystemDeparture.detachDistanceAu(system.planets.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0)

    /**
     * 按当前船位重建行星轨道线（**唯一入口**）。
     *
     * ## 为什么收成一个方法
     *
     * 三条路径都要画同一批线：到站预装、调试摆位、超巡每帧。三条路径各自算一遍的话，
     * "用哪个船位 / 哪个锁定名"必然在某一条上写错 —— 而错的后果是"线穿过行星"这条
     * 硬承诺悄悄失效，画面上只是"线歪了一点"，很难归因。
     *
     * 记账也在这里：`OrbitRingRefreshGate` 判"要重建"时先记账再返回 true，
     * 调用方拿不到"判定了但不记账"的中间态（BUG-0023 的教训）。
     *
     * @param system 行星系
     * @param cruise 用来投影的船位（AU）
     * @param starStageDirection 主星天球方向（与 `SystemSkyFromCruise.bodiesOf` 同一个）
     * @param lockedPlanetName 锁定行星的名字；`null` = 无锁定
     * @param force true = 跳过判据直接重建（到站 / 调试摆位这类"船位刚被外部改写"的场合）
     */
    private fun refreshOrbitRings(
        system: com.spacetraveler.universe.PlanetarySystem,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
        lockedPlanetName: String?,
        force: Boolean = false,
    ) {
        val space = space ?: return
        val ringCount = system.planets.size
        if (ringCount <= 0) {
            space.clearOrbitRings()
            orbitRingRefresh.reset()
            return
        }
        // 帧序号在**判定之前**自增：它表示"这是第几次问要不要重建"，
        // 而不是"第几次真的重建" —— 后者由 `shouldRefresh` 自己记账。
        orbitRingFrameIndex++
        // 分组建网格的待办与门控无关：船停着不动时门控永远不通过，
        // 不在这里兜底推进的话第 2、3 组会一直缺着（窗外只剩三分之一的轨道线）。
        space.pumpPendingOrbitGroupBuilds()
        if (!force && !orbitRingRefresh.shouldRefresh(
                cruise,
                lockedPlanetName,
                ringCount,
                orbitRingFrameIndex,
            )
        ) {
            return
        }
        // 两个埋点分开：`pathsOf` 是纯 Kotlin 的几何投影（可搬后台），
        // `showOrbitRings` 里是平台网格替换（只能主线程）。两者修法完全不同，
        // 合成一个 `ST/cruiseOrbitRings` 时无法判断该优化哪一边（2026-11-10 卡顿复查）。
        val maybePaths = perfTrace("ST/cruiseOrbitPaths") {
            SystemOrbitRings.pathsOf(
                system = system,
                cruise = cruise,
                starStageDirection = starStageDirection,
                lockedPlanetName = lockedPlanetName,
            )
        }
        // 小行星带（天球投影淡带）：只有带存在的系统（太阳系）才追加。
        // 与行星轨道线合并进同一批、同一套分组建网格 —— 带圈颜色暗、无行星高亮，
        // 是背景尘埃，不参与行星线的锁定/重合归一（两者独立归一，见 beltPathsOf）。
        val belt = AsteroidBelts.beltOf(system.id)
        val withBelt =
            if (belt == null) {
                maybePaths
            } else {
                maybePaths + SystemOrbitRings.beltPathsOf(belt, cruise, starStageDirection)
            }
        perfTrace("ST/cruiseOrbitUpload") { space.showOrbitRings(withBelt) }
        // `force` 路径跳过了 `shouldRefresh`，也就跳过了它的记账；不在这里补一笔，
        // 账本会一直停在"没画过"⇒ 下一帧又整片重建一次，且状态日志里的条数永远是 0。
        if (force) {
            orbitRingRefresh.markDrawn(cruise, lockedPlanetName, ringCount, orbitRingFrameIndex)
        }
    }

    /**
     * 气巨 / 冰巨的**云顶高程**（米，相对流体层顶）；其它天体返回 null。
     *
     * 云顶取 [GasGiantDescent] 的 1 bar 层（木星 85 km / 冰巨 70 km）：它是下降剖面里
     * 唯一有实测锚点的高度（Galileo 探针 1 → 10 bar 约 80–90 km），也是"窗外该画
     * 云层内部还是云顶条带"的分界。
     *
     * @param geometry 本帧分带几何（只读 `planet` 判类别）
     */
    private fun gasDeckTopAltitudeM(geometry: SurfaceBandGeometry): Double? {
        val planet = geometry.planet ?: return null
        val kind = PlanetLanding.surfaceKindOf(planet)
        if (kind != PlanetSurfaceKind.GAS_GIANT && kind != PlanetSurfaceKind.ICE_GIANT) return null
        return GasGiantDescent.forPlanet(kind).cloudTopAltitudeM
    }

    /**
     * 气巨 / 冰巨的**出舱交接单**：站在流体层顶的光谱海面上（`P2-B10` 第二阶段，2026-11-30）。
     *
     * ## 为什么只在停靠高度发
     *
     * 落点是**流体层顶（10 bar）那张光学面**。舱内早有一张恒 0 的伪高度场
     * （`TerrainHeightField.flat`，见 `landing-and-terrain.md` §11 #10）负责碰撞与 5 m 停靠，
     * 所以"站得住"只在停靠高度附近成立。在 45 km 的云层里发交接单，等于让玩家站到
     * 一片不存在的云上 —— 那是原则 1 的假状态，不是"先能用"。
     *
     * 其余高度一律**撤回**（置 `null`）而不是保留上一帧：`EgressGate` 只读"有没有交接单"，
     * 残留一张会让爬升到 45 km 之后仍然可以出舱。
     *
     * ## 为什么用平坦伪高度场
     *
     * 光谱海本来就是平的（流体层顶），`GasGiantSeaFloor` 已经把地表色板换成光谱海色板，
     * 所以地表侧不需要另一套网格生成器。真正的"起伏"由 `GasGiantSeaSkin` 的涟漪负责，
     * 那是**着色**不是几何 —— 玩家踩上去不会穿模。
     *
     * @param geometry 本帧几何（`contactHeightM` 已写入）
     * @param system 行星系（主星温度 / 光度，与岩质 T3 同源）
     * @param live 本帧船位（到主星距离）
     * @param eyeAltitudeM 眼相对流体层顶的高程（米）
     */
    private fun publishGasGiantSeaHandover(
        geometry: SurfaceBandGeometry,
        system: PlanetarySystem,
        live: SystemCruiseState,
        eyeAltitudeM: Double,
    ) {
        val planet = geometry.planet ?: return
        val kind = PlanetLanding.surfaceKindOf(planet)
        if (kind != PlanetSurfaceKind.GAS_GIANT && kind != PlanetSurfaceKind.ICE_GIANT) return
        // 只有停在流体层顶上才给出舱：升降途中（`isDocked == false`）一律撤回。
        if (!surfaceApproach.isDocked || eyeAltitudeM > GAS_SEA_EGRESS_MAX_ALTITUDE_M) {
            lastSurfaceHandover = null
            return
        }
        val field = terrainFieldOf(planet) ?: return
        val anchor = geometry.outwardDirectionUnit
        val sunDirectionBody = surfaceBands.sunDirectionOf(geometry, cruiseStarDirection)
        val groundHeightM = field.contactHeightM(anchor)
        lastSurfaceHandover =
            SurfaceHandover(
                bodyLabel = geometry.body.label,
                // 半径与高度场同源：`terrainFieldOf` 用的是 `profileOf.surfaceRadiusM`（流体层顶 10 bar），
                // 差一个数就会让地形壳与碰撞面错开（合成场景里是"站在海里"）。
                body = PlanetLanding.bodyScaleOf(planet).copy(radiusM = PlanetLanding.profileOf(planet).surfaceRadiusM),
                surfaceKind = kind,
                field = field,
                anchorDirection = anchor,
                groundHeightM = groundHeightM,
                sunDirectionBody = sunDirectionBody,
                skyToStage = flight?.state?.value?.skyRotation ?: FlightQuat.IDENTITY,
                starTemperatureK = system.centerTemperatureK,
                starLuminositySolar = system.centerLuminositySolar,
                starDistanceAu = live.distanceToStarAu(),
                shipYawRadians = 0f,
                playerCount = 1,
                capturedAtNanos = System.nanoTime(),
            )
        // 一行证据：出舱前要能从日志里读到"这次出舱踩在哪个面上"
        FlightTrace.line(TraceChannel.RENDER) {
            "T2 气巨海面出舱就绪 天体=${geometry.body.label} 眼高=" +
                "${"%.1f".format(Locale.US, eyeAltitudeM)}m 落点高=${"%.1f".format(Locale.US, groundHeightM)}m"
        }
    }

    /**
     * 推进 **T2 曲壳带**：把窗外最大那颗天体投影成一张逐纹素光栅化的窗面图像。
     *
     * ## 为什么这一带不能继续用球面代理
     *
     * T1 的球面代理受"球心不许出天球壳"限制，舷窗 1.2×0.8 m 时最多画到约 **27.7°** 半角
     * （`PortholeSpace.surfaceShellHandoverDeg` = `maxFaithfulHalfAngleDeg`）。
     * 再往里，球面代理只能回收角径 —— 玩家看到"天体不再变大，只有花纹在变"。
     * 真实 60° 以上是**铺满整窗的地表**，球面代理只能画出一个远处的球。
     *
     * ## 判据与回滞
     *
     * 进入用 `PortholeSpace.surfaceShellHandoverDeg()`（**房间尺度算出来的保角径上限**，
     * 实测 27.7°，不是固定的 60°），退出用该阈值减 `BAND_HYSTERESIS_DEG`（2°）。
     * 60° 仍是物理分带边界（`SurfaceBandSpec.T1_T2_BOUNDARY_DEG`）与升档锁判据，
     * 两者语义不同：一个问"该怎么画"，一个问"算哪一带、能不能升档"。
     *
     * ## 超过 85° 之后怎么办
     *
     * T3（真实分块地形）尚未实现；继续用同一套逐纹素投影是正确的降级：
     * 射线-球面求交在 90° 附近依然成立，只是纹素地距更小、地表细节更满。
     *
     * @param bodies 本帧的天体列表（主星在前）
     * @param live 本帧船位（AU，系内局部）
     * @param system 行星系
     */
    private fun advanceSurfaceShellBand(
        bodies: List<SkyBody>,
        live: SystemCruiseState,
        system: PlanetarySystem,
        deltaSeconds: Double,
    ) {
        val space = space ?: return
        // 跃迁档没有贴地带：统一出口先撤所有权（见 dropSurfaceOwnership），本帧不再进 T2 / T3。
        // 必须放在最前面：`advanceSystemCruise` 在 SYSTEM-DETACH 那一帧会提前 return，
        // 根本走不到下面按半角判断的退出支（BUG-0127 的现场）。
        val tier = flight?.tier()
        if (tier != null && tier.isJump) {
            dropSurfaceOwnership("跃迁档=${tier.titleZh}")
            return
        }
        // 判据必须用**物理**半角：SkyBody.halfAngleDegrees 是"显示用"的，被截在
        // MAX_HALF_ANGLE_DEG = 60°。拿它当判据等于"只要显示被截住就进带" ——
        // 今天刚好与边界同值，但把那个上限一改（比如抬到 85°）就再也不会进 T2。
        val gravity = surfaceBands.widestGeometryOf(bodies, live, system)
        if (gravity == null) {
            // 本帧没有任何天体可贴：T2 / T3 的残留同样要撤（这条以前只隐藏了 T2 窗面）
            dropSurfaceOwnership("本帧没有可贴地天体")
            return
        }
        // ---- 登陆许可闸（2026-11-30）----
        // 主分支只开放类地行星（`LandingPermission.enabled`）：其余天体不接管 T2/T3，
        // 保持在球外档。闸放在这里而不是 painter 里，是因为"进不进带"是**产品口径**，
        // 不是画面细节：放在后面会让 T2 窗面、地形槽、出舱交接单先建起来再撤。
        val bodyClass = gravity.landingBodyClass
        if (!LandingPermission.allows(bodyClass)) {
            // 只在**真的还占着画面**时撤：`dropSurfaceOwnership` 会 reset 地形 rig，
            // 逐帧调等于每帧一次 teardown。
            if (surfaceHandover.isActive || space.hasSurfaceView()) {
                dropSurfaceOwnership(
                    "登陆许可未开放 天体=${gravity.body.label} 类别=${bodyClass.label} " +
                        "（${LandingPermission.describe()}）",
                )
            }
            val logKey = "${gravity.body.label}|${bodyClass.name}"
            if (landingPermissionLogKey != logKey) {
                landingPermissionLogKey = logKey
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-GATE: 不接管近域 天体=${gravity.body.label} 类别=${bodyClass.label} " +
                        "（${LandingPermission.describe()}）",
                )
            }
            return
        }
        landingPermissionLogKey = null
        val degrees = gravity.halfAngleDegrees
        // 脚下接触面高度（米，相对平均球面）：T2 的求交球面必须落在这一点上。
        // 盆地里"离地 838 m"的船离平均球面是 −1491 m，光栅器会判成"眼在天体内"
        // 而整幅跳过（2026-11-26 火星 −2336 m 盆地实测：覆盖 0.0%、足迹 0.0 m）。
        val painted = gravity.withContactHeightM(contactHeightAt(gravity, system))
        // 气巨 / 冰巨：**云顶之上不进 T2**（P2-B10，2026-11-30）。
        //
        // T2 窗面画的是"云层内部的云墙 + 光谱海"，它在云顶之上并不成立：以前这里不判
        // 高度，木星 45 km 与 90 km 是同一幅不透明云墙（实测窗区平均差 2.5/255）。
        // 云顶之上交给 `PROXY` 条带球（"从外面看这颗星"），云顶以下才进 T2，
        // 交界处由 `GasGiantDescent.whiteout` 的白化盖住（云顶处白化 = 1）。
        val deckTopM = gasDeckTopAltitudeM(painted)
        // 云顶以下的高度（米）：只在气巨 / 冰巨 + 云顶以下时非空，用来判"要不要发海面出舱单"。
        var gasSeaAltitudeM: Double? = null
        if (deckTopM != null) {
            val eyeAltitudeM = painted.distanceAu * AstronomicalUnit.METERS_PER_AU - painted.paintingRadiusM
            if (eyeAltitudeM > deckTopM) {
                dropSurfaceOwnership(
                    "气巨云顶之上 天体=${gravity.body.label}" +
                        " 眼高=${"%.1f".format(Locale.US, eyeAltitudeM / 1_000.0)}km" +
                        " 云顶=${"%.1f".format(Locale.US, deckTopM / 1_000.0)}km",
                )
                return
            }
            gasSeaAltitudeM = eyeAltitudeM
        }
        // 进入阈值不是固定的 60°：球面代理的保角径上限取决于**房间尺度**
        // （眼到窗 + 天球壳深），到那个角再往里代理只会"天体不再变大"。
        // 60° 是物理分带 / 升档锁的边界，两者语义不同（见 `surfaceShellHandoverDeg`）。
        val proxyEnterDegrees = space.surfaceShellHandoverDeg()
        // 逐像素四边形能接管得更早（ADR-0026）：它是不透明的，只在**圆面铺满整窗**时安全 ——
        // 那个角是纯几何算出来的（偏心角 + 窗内最大偏离角 + 余量），通常比代理上限小得多。
        // 取两者的**较小值**：谁能更早画出正确画面就用谁；`null` = 没有窗能被盖满（保持原判据）。
        val quadEnterDegrees = space.surfaceQuadCoverageDeg(gravity.body.direction)
        val liveEnterDegrees =
            if (quadEnterDegrees == null) proxyEnterDegrees else minOf(proxyEnterDegrees, quadEnterDegrees)
        val wasActive = surfaceHandover.isActive
        val active = surfaceHandover.update(liveEnterDegrees, degrees)
        // 回到带内 = 取消排队中的拆场（瞬时回摆不该付一次 18 s 重建）。
        // 放在这里而不是 `!active` 分支：一帧只判一次，两个分支互斥。
        if (active) surfaceTeardownCountdownSeconds = null
        if (wasActive != active) {
            // 全流程证据：T1 球面代理 ⇄ T2 曲壳带的交接（"抵达后窗外有没有内容"的第一道门）
            flowT2Active = active
            FlightTrace.gate("T2_TAKEOVER", active) {
                "天体=${gravity.body.label} 半角=${"%.2f".format(degrees)}°" +
                    " 进入阈值=${"%.1f".format(liveEnterDegrees)}°" +
                    " 代理上限=${"%.1f".format(proxyEnterDegrees)}°" +
                    " 圆面覆盖=${quadEnterDegrees?.let { "%.1f".format(it) } ?: "无"}°"
            }
            FlightTrace.line(TraceChannel.RENDER) {
                "T2 曲壳带 ${if (active) "接管" else "退出"}" +
                    " 天体=${gravity.body.label} 半角=${"%.2f".format(degrees)}°" +
                    " 阶段=${flowWatchdog.stage?.token ?: "?"}"
            }
        }
        if (!active) {
            // 离开 T2 带 = 离开 T3 带（T3 是 T2 的子带）。撤销动作统一走 dropSurfaceOwnership：
            // 它同时隐藏 36 个地形槽（旧版只清记账，槽位实体仍可见 —— BUG-0127）。
            dropSurfaceOwnership("半角跌破退出阈值 天体=${gravity.body.label} 半角=${"%.2f".format(degrees)}°")
            if (wasActive) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "SURFACE-BAND: 退出曲壳带 天体=${gravity.body.label} 半角=${"%.2f".format(degrees)}°" +
                        "（退出阈值=${"%.0f".format(surfaceHandover.effectiveEnterDegrees(liveEnterDegrees) -
                            SurfaceBandSpec.BAND_HYSTERESIS_DEG)}°）",
                )
            }
            return
        }
        // 气巨 / 冰巨：**T2 真的接管了**才发海面出舱交接单。
        // 不在带里就没有"窗外那片海"可言；在带里但没停靠 / 不在流体层顶，
        // `publishGasGiantSeaHandover` 会撤回（`EgressGate` 读的是"有没有交接单"）。
        gasSeaAltitudeM?.let { altitudeM -> publishGasGiantSeaHandover(painted, system, live, altitudeM) }
        // ---- T3 贴地带（真几何地形，切片 D 第一档）----
        // T3 是 T2 的子带（贴得更近），半角更大。先试 T3：固体天体 + 视距够到地平线才接管，
        // 否则退回 T2 窗面四边形（降级路径，硬约束 3 的"不要世界尽头"）。
        if (advanceTerrainBand(gravity, system, live.distanceToStarAu(), deltaSeconds)) {
            return
        }
        // 没接管：解除"地形拥有这颗天体"，T2 窗面 / 球面代理照旧负责它。
        // **例外**：起飞退层交接进行中时地形还在上屏当背板（见 `terrainExitHandoverSinceNanos`）——
        // 此刻解除归属会让代理球 / impostor 按"没有地形"重建，正好在交叉期多画一个东西。
        if (!terrainExitHandoverActive) {
            space.setTerrainOwnedBody(null)
        }
        // 没有地形就没有地面天空：退回 T2 窗面时窗外不该留一片大气蓝。
        // 同样的例外：收掉天空会让背板上只剩星空，与正在淡入的 T2 图像混合成"蓝 + 黑"。
        if (!terrainExitHandoverActive) {
            space.hideSkyDome()
            space.hideCloudDome()
            space.hideAirDome()
            space.hideCloudPuffs()
            space.hideSunDisk()
            noteRenderVisibility(
                skyDome = false,
                cloudDome = false,
                cloudPuffs = false,
                sunDisk = false,
                label = gravity.body.label,
            )
        }
        // 星空层朝向还回飞行姿态（覆盖只在贴地带有效）。交接期间例外：地形还在画，
        // 星空必须仍是当地地平线基，否则背板上的天顶会跟着船转。
        if (!terrainExitHandoverActive) {
            space.setGroundSkyOrientation(null)
        }

        val painter =
            surfaceBands.painter(painted, system, cruiseStarDirection)
                ?: run {
                    // 构造失败（未知类型 / 退化方向）：退回球面代理，不要留一块黑窗
                    surfaceBandReadout =
                        "判据 半角=${"%.2f".format(degrees)}°（着色器构造失败，退回球面代理）"
                    space.hideSurfaceView()
                    surfaceHandover.reset()
                    return
                }
        // GPU 版参数：只有"行星 / 卫星"这一类有（恒星的光球没有对应着色器图）。
        // 这里不做"能不能走 GPU"的判断 —— 那是逐窗量的函数（足迹 / 眼距），
        // 只有窗面模块知道，判据在 `PortholeSpace.useShaderSurface`。
        val shader =
            surfaceBands.shaderRequest(gravity, system, cruiseStarDirection, live.distanceToStarAu())
        surfaceBandReadout =
            "判据 半角=${"%.2f".format(degrees)}° 眼距=${"%.0f".format(painter.eyeDistanceM)}m " +
                "地距=${"%.1f".format(painter.eyeDistanceM - painter.radiusM)}m " +
                "接触面=${"%.1f".format(painted.contactHeightM)}m " +
                "光向·视线=${surfaceBands.sunFacingText(gravity, painter)} " +
                "GPU参数=${if (shader != null) "有" else "无"}"
        if (!wasActive) {
            Log.i(
                TAG_EDITOR_HOST,
                "SURFACE-BAND: 进入曲壳带 天体=${gravity.body.label} 类型=${gravity.body.kind.label} " +
                    "半角=${"%.2f".format(degrees)}°（进入阈值=${"%.0f".format(liveEnterDegrees)}°" +
                    " = 代理上限${"%.1f".format(proxyEnterDegrees)}° / 圆面覆盖${quadEnterDegrees?.let { "%.1f".format(it) } ?: "无"}°" +
                    "，本带锁定于此值，GPU=${if (shader != null) "可用" else "不接管"})",
            )
        }
        space.showSurfaceView(painter, gravity.body.label, shader)
        // 全流程证据：T2 窗面在画什么（CPU 贴图 / GPU 着色器 / 眼距）。2 Hz 足够，
        // 逐帧写会把 T3-DIAG 与阶段行淹掉。
        FlightTrace.lineThrottled(
            key = "t2.surface.view",
            intervalSeconds = 0.5,
            channel = TraceChannel.RENDER,
        ) {
            "T2 窗面 天体=${gravity.body.label} 半角=${"%.2f".format(degrees)}°" +
                " GPU=${if (shader != null) "有" else "无"}" +
                " 眼距=${"%.0f".format(painter.eyeDistanceM)}m" +
                " 地距=${"%.1f".format(painter.eyeDistanceM - painter.radiusM)}m" +
                " 阶段=${flowWatchdog.stage?.token ?: "?"}"
        }
    }

    /**
     * 脚下**接触面**高度（米，相对平均球面）：T2 求交球面要抬到这一点。
     *
     * ## 为什么必须在宿主里算
     *
     * `SurfaceBandAssembly.geometryOf` 只拿天体表与船位，拿不到地形高度场（那是宿主的缓存，
     * 与碰撞侧共用一份）。所以几何先不带高度算出来，在这里补一笔。
     *
     * 只有岩质 / 卫星有高度场；气巨的接触面就是参考壳、恒星的光球就是参考壳，
     * 两者返回 `0`（与改动前的行为一致）。
     *
     * @param geometry 本帧该天体的几何（`planet` / `moon` 二选一或都为空）
     * @param system 当前行星系（卫星高度场按 `<系统>/moon/<名>` 取）
     * @return 接触面高度（米）；没有高度场时 `0.0`
     */
    private fun contactHeightAt(geometry: SurfaceBandGeometry, system: PlanetarySystem): Double {
        val planet = geometry.planet
        if (planet != null) {
            return terrainFieldOf(planet)?.contactHeightM(geometry.outwardDirectionUnit) ?: 0.0
        }
        val moon = geometry.moon
        if (moon != null) {
            return terrainFieldOf(system.id, moon).contactHeightM(geometry.outwardDirectionUnit)
        }
        return 0.0
    }

    /**
     * 撤掉一切"贴地 / 贴空"的画面所有权：T3 地形槽、T2 窗面、地面天空、体积云、太阳盘、天球朝向。
     *
     * ## 为什么必须集中成一个出口
     *
     * 贴地所有权有**五条**退出路径：半角跌破阈值（`advanceSurfaceShellBand`）、
     * 视距不够（`advanceTerrainBand` 退 T2）、本帧没有任何天体（`gravity == null`）、
     * **进跃迁档**、以及**飞出这个行星系**（`SYSTEM-DETACH`）。2026-11-18 之前前两条各抄了
     * 一份清理代码，后两条完全没清 —— 于是 36 块 T3 地形留在 `terrainRoot`（窗心）继续可见，
     * 船一进跃迁就"带着地表世界一起飞"（BUG-0127）。
     *
     * 新增一条退出路径时**只调这里**，不要再抄第二份清理代码。
     *
     * ## 幂等
     *
     * 每帧调也安全：`hideSurfaceView` / `hideSkyDome` 等自身幂等；
     * `TerrainSurfaceRig.reset` 只是 36 次 `isVisible=false` 与清队列。只在真的撤掉了可见
     * 内容时打日志，所以长时间跃迁不会每帧刷一行。
     *
     * **不清 `terrainSurfaceRigBodyLabel`**：回到同一颗天体时槽位资源要复用（重建 36 份
     * `createWithMeshModel` 约 18 s，见 BUG-0049 第 19 次）。
     *
     * @param reason 日志用：哪条路径撤的（半角 / 跃迁档 / SYSTEM-DETACH）
     */
    private fun dropSurfaceOwnership(reason: String) {
        val space = space ?: return
        // 先拿走 rig 的引用：`reset` 之后它可能被 `destroySurfaceWorld` 置空，日志还要读它的可见槽位
        val rig = terrainSurfaceRig
        // reset 返回真正隐藏的槽位数：它同时把 streamer 记账清空，回到带内会重新流式上传
        val hiddenChunks = rig?.reset() ?: 0
        // 声明式交还画面归属（BUG-0127 的结构闸门）：即使某条退出路径以后忘了调 reset，
        // `update` 也不会再上传 / show 任何槽位 —— 漏撤的后果从"永久残留"降为"这一帧没画完"。
        rig?.setOwnershipActive(false)
        // 撤销所有权（离开 T3 带 / 跃迁 / 飞出星系）：下一次接管必须重新凑够内环
        terrainTakeoverLatch.reset()
        // 预装配签名同清：撤掉之后重新进场要能重新打一行 `T3-PRELOAD`
        terrainPreloadKey = null
        // 起飞退层交接一并作废：这条路径已经是"整个带都不要了"，没有"再等窗面盖上来"可言
        terrainExitHandoverSinceNanos = 0L
        terrainPublishedLastFrame = false
        val bandWasActive = surfaceHandover.isActive
        val viewWasVisible = space.hasSurfaceView()
        val terrainWasOwned = space.isTerrainActive()
        surfaceHandover.reset()
        // 出舱交接单一起作废：`EgressGate` 读的是"有没有交接单"，留着会让带外也能出舱。
        // 岩质那边每帧在 T3 分支里重写，气巨那边由 `publishGasGiantSeaHandover` 重写。
        lastSurfaceHandover = null
        // 解除"地形拥有这颗天体"：带外由贴片 / 球面代理 / T2 窗面照常负责
        space.setTerrainOwnedBody(null)
        space.hideSurfaceView()
        // 地面天空 / 体积云 / 太阳盘都是"贴地带"的装饰层，带外留着就是一片假大气蓝
        space.hideSkyDome()
        space.hideCloudDome()
        space.hideAirDome()
        space.hideCloudPuffs()
        space.hideSunDisk()
        // 星空层朝向还回飞行姿态（覆盖只在贴地带有效）
        space.setGroundSkyOrientation(null)
        surfaceBandReadout = null
        // 渲染边沿状态一并归零：下一次接管必须重新写一行 RENDER（否则"又画上了"是静默的）
        flowT2Active = false
        flowT3Label = null
        noteRenderVisibility(
            skyDome = false,
            cloudDome = false,
            cloudPuffs = false,
            sunDisk = false,
            label = "-",
        )
        // 贴地所有权一撤，着陆锁存也必须解除：留着它会让下一处"看起来已着陆"而其实在太空里
        landedLatched = false
        landedBodyLabel = null
        // **但「贴到地板」的接触锁存不许在这里清**（BUG-0201 第 2 次，2026-11-26）。
        // 本函数在"带外"分支里**每帧**都被调用（`advanceSurfaceShellBand` 的 `if (!active)`），
        // 于是这里的 `surfaceContactLatched = false` 会把地板闸的"每次接触只报一行"锁存
        // 每帧重置一次 ⇒ `贴到地板` 变成每帧一行（中子星旁实测 20 813 行、`已离开表面间隙` 0 行），
        // 观感是"贴着星面刷屏"。接触锁存只属于地板闸，与 T2 / T3 的画面所有权无关：
        // 真正需要清它的是**重新摆船**的入口（到站 / 调试传送 / 换系），那几处各自显式清过。
        // `landedLatched` 仍在这里清：它表达的是"已经落在地上"，丢了地面画面就没有意义。
        // `sun phase` 的天顶退回调试摆位给的点（带外没有 T3 锚点，别留着上一颗天体的子点）
        terrainSunZenithBody = null
        // ---- 世界尺度拆场（2026-11-25）----
        // 出带 ≠ 立刻拆：瞬时回摆会让人站在地面原地转头就付 18 s 重建。这里只**排队**，
        // 倒计时到点仍在本尺度外才真拆（见 `surfaceTeardownCountdownSeconds`）。
        queueSurfaceWorldTeardown(reason)
        if (hiddenChunks > 0 || bandWasActive || viewWasVisible || terrainWasOwned) {
            // 全流程证据：贴地所有权撤销（"离开地表 / 飞出星系 / 进跃迁档"的统一出口）。
            // `实际=` 是**撤完后重新读一遍实体可见性**：前半段全是"我们叫了清理"的意图，
            // 只有这一项能证明残留没留在 ECS 里（用户报的"旧场景没闭环"就是这两者分叉）。
            val actualOwner = space?.windowOwnershipProbe() ?: "未建"
            // `T3可见=` 读的是 ECS `ModelComponent.isVisible`（不是记账）：这一项为 0 才等于
            // "旧场景真的从场景图里撤下去了"（BUG-0127 的判据，用户报的"没闭环"就是这里分叉）
            val remainingChunks = rig?.visibleSlotCount ?: 0
            FlightTrace.line(TraceChannel.RENDER) {
                "撤贴地所有权 原因=$reason 地形块=$hiddenChunks" +
                    " 曲壳带=${if (bandWasActive) "开" else "关"}" +
                    " 窗面=${if (viewWasVisible) "在画" else "无"}" +
                    " 阶段=${flowWatchdog.stage?.token ?: "?"}" +
                    " | 实际=$actualOwner T3可见=$remainingChunks"
            }
            Log.i(
                TAG_EDITOR_HOST,
                "SURFACE-EXIT: 撤贴地所有权（$reason）地形块=$hiddenChunks " +
                    "曲壳带=${if (bandWasActive) "开" else "关"} 窗面=${if (viewWasVisible) "在画" else "无"} " +
                    "实际=$actualOwner T3可见=$remainingChunks",
            )
        }
    }

    /**
     * 给「表面世界拆场」排队（幂等；已在排队时什么也不做）。
     *
     * 只回答"该不该拆、什么时候拆"；真拆在 [destroySurfaceWorld]。
     * 拆的对象只认**表面世界自己**的东西：T3 地形槽 + T2 窗面 + 天穹 / 云穹 / 云团 / 太阳盘。
     * 星点层 / 深空层 / 天球底图属于「行星系」与「星系」尺度，不归这里管。
     *
     * @param reason 触发这次出带的路径（只用于日志）
     */
    private fun queueSurfaceWorldTeardown(reason: String) {
        if (surfaceTeardownCountdownSeconds != null) return
        val space = space
        val hasTerrain = terrainSurfaceRig != null
        val hasSurface = space?.hasSurfaceWorldContent() == true
        if (!hasTerrain && !hasSurface) return
        surfaceTeardownCountdownSeconds = SURFACE_TEARDOWN_DELAY_SECONDS
        FlightTrace.line(TraceChannel.RENDER) {
            "世界拆场排队 尺度=表面 原因=$reason" +
                " 倒计时=${"%.1f".format(Locale.US, SURFACE_TEARDOWN_DELAY_SECONDS)}s" +
                " 地形rig=${if (hasTerrain) "在" else "无"}"
        }
    }

    /**
     * 每帧推进拆场倒计时：到点就调用 [destroySurfaceWorld]。
     *
     * 只被 [advanceFlight] 调一次。**不在这里判"要不要拆"** —— 判据在
     * [queueSurfaceWorldTeardown]，这里只数时间，所以"拆或不拆"只有一个决策点。
     *
     * @param deltaSeconds 本帧步长（秒）；非有限值 / 非正数按 0 处理（不推进，避免卡死在 0.0001）
     */
    private fun advanceSurfaceWorldTeardown(deltaSeconds: Double) {
        val countdown = surfaceTeardownCountdownSeconds ?: return
        val step = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0
        val next = countdown - step
        if (next > 0.0) {
            surfaceTeardownCountdownSeconds = next
            return
        }
        surfaceTeardownCountdownSeconds = null
        destroySurfaceWorld(
            "出带确认=${"%.1f".format(Locale.US, SURFACE_TEARDOWN_DELAY_SECONDS)}s",
        )
    }

    /**
     * **销毁**「天体表面世界」：T3 地形 rig（36 槽实体 + 网格 + 片元材质 + 地平线贴图）
     * 与 [PortholeSpace.disposeSurfaceWorld]（T2 窗面 + 天空四件）。
     *
     * ## 与 `reset()` 的区别
     *
     * `reset()` 只做 36 次 `isVisible=false` + 清流式记账，槽位资源全留着 —— 那是**带内临时**收起。
     * 本函数是负责人 2026-11-25 定的口径：离开这个天文尺度就**真拆**，只留身份
     * （`bodyPath` / `system.id`），回访时按同一身份重建（ADR-0018）。
     *
     * ## 代价
     *
     * 回访要重建 36 块地形（约 18 s 墙钟，时间闸 100 ms/帧）与 4 件天空（各约 0.5 s）。
     * 这条代价**记在日志里**（`世界拆场 … 耗时=`），下次要判断"拆得太频繁"直接看它。
     *
     * @param reason 日志用：哪条路径拆的
     */
    private fun destroySurfaceWorld(reason: String) {
        val rig = terrainSurfaceRig
        terrainSurfaceRig = null
        terrainSurfaceRigBodyLabel = null
        terrainSurfaceRigSunDirection = null
        terrainSurfaceRigBuildScope?.cancel()
        terrainSurfaceRigBuildScope = null
        terrainTakeoverLatch.reset()
        val startedNanos = System.nanoTime()
        val rigReport =
            if (rig == null) {
                "无"
            } else {
                val slots = runCatching { rig.describe() }.getOrDefault("读数失败")
                runCatching { rig.dispose() }
                    .fold(
                        onSuccess = { slots },
                        onFailure = { "释放失败(${it.javaClass.simpleName}: ${it.message})" },
                    )
            }
        val spaceReport = space?.disposeSurfaceWorld(reason) ?: "无舷窗"
        val elapsedMs = (System.nanoTime() - startedNanos) / NANOS_PER_MILLISECOND
        FlightTrace.line(TraceChannel.RENDER) {
            "世界拆场 尺度=表面 原因=$reason 耗时=${elapsedMs}ms T3=($rigReport) $spaceReport"
        }
        Log.i(
            TAG_EDITOR_HOST,
            "SURFACE-DISPOSE: 表面世界已拆（$reason）T3=($rigReport) $spaceReport 耗时=${elapsedMs}ms",
        )
    }

    /**
     * 窗外画面 + 船位探针（1 Hz，`STATE` 通道）。
     *
     * ## 为什么一行里同时打"归属"和"船位"（2026-11-25）
     *
     * 用户报"飞往火星时舷窗下半部分还是某天体的地面"。要区分三种完全不同的成因：
     *
     * | 归属 | 船位 | 结论 |
     * | --- | --- | --- |
     * | 窗面>0 或 T3=接管 | 离地小 | 正常：近场就该画地面 |
     * | 窗面=0 且 T3=无 | 离地大 | 正常：太空里不该有地面 |
     * | 窗面>0 / T3=接管 | 离地大 | **没闭环**：旧场景没撤（本探针的靶子） |
     * | 窗面=0 且 T3=无 | 离地小 | 该画没画：窗面没建 / 建了没显示 |
     *
     * 分开打两行时，日志里对不上"同一帧"，只能靠时间戳猜；合成一行后这条判据是确定的。
     *
     * 船位三项都是**天体固定系**口径（与 `surface where` / `T3-DIAG` 同源）：
     * 纬度 / 经度 / 离地（离面 − 该点接触面高），姿态是相对当地地平线的航向/俯仰/翻滚。
     * 没有可见天体时只打归属与档位，并写明"船位=无"（不拿上一颗天体的读数充数）。
     * **远场（离面 ≥ 1 000 km）不打经纬度**：那时的"最大半角天体"往往已经是主星，
     * 经纬度只是相对恒星的球坐标，离地是 10¹¹ m 量级，读出来会把人带偏。
     */
    private fun probeSurfaceFrame() {
        val space = space ?: return
        // 出口侧自检（BUG-0127）：**意图**说"不在贴地带"时，ECS 里不许有可见地形槽。
        // 放在节流之外每帧跑：代价是 36 次布尔读；收益是任何"漏调 reset"的退出路径
        // 最多残留一帧，并在日志里被点名（而不是等玩家飞到下一颗行星才发现）。
        val rig = terrainSurfaceRig
        if (rig != null && !surfaceHandover.isActive) {
            val leaked = rig.visibleSlotCount
            if (leaked > 0) {
                runCatching { rig.reset() }
                    .onFailure { Log.w(TAG_EDITOR_HOST, "T3-LEAK: 强制复位失败 -> ${it.message}") }
                rig.setOwnershipActive(false)
                Log.w(
                    TAG_EDITOR_HOST,
                    "T3-LEAK: 带外仍有 $leaked 块地形可见，已强制隐藏" +
                        "（档位=${flight?.tier()?.name ?: "?"} 阶段=${flowWatchdog.stage?.token ?: "?"}）",
                )
            }
        }
        FlightTrace.lineThrottled(
            key = "surface.frame",
            intervalSeconds = 1.0,
            channel = TraceChannel.STATE,
        ) {
            val owner = space.windowOwnershipProbe()
            val tierName = flight?.tier()?.name ?: "?"
            val snapshot = currentSurfaceNavigationSnapshot()
            if (snapshot == null) {
                "窗外·归属 $owner 天体=无 档位=$tierName 船位=无（不在行星系 / 无可见天体）"
            } else {
                val gravity = snapshot.geometry
                // 外法线必须取"球心 → 眼"：经纬度与接触面高都在这条方向上取（BUG-0138）
                val up = gravity.outwardDirectionUnit
                val altitudeAboveSurfaceM = snapshot.altitudeM
                // 远场（例如刚飞出地球、窗外最大半角的那颗已经是太阳）没有"所在天体世界"的语义：
                // 经纬度是相对主星的球坐标，离地是 10¹¹ m 量级，打出来只会把人带到错的方向。
                // 近场（1 000 km 内）才给经纬度 / 离地 / 接触面高 —— 与 `贴地·接触` 同一门槛。
                val nearSurface = altitudeAboveSurfaceM < SURFACE_CONTACT_PROBE_MAX_ALTITUDE_M
                val poseText =
                    if (!nearSurface) {
                        " | 船位 远场 离面=${"%.3e".format(Locale.US, altitudeAboveSurfaceM)}m（无经纬度语义）"
                    } else {
                        val planet = SolarSystem.planetNamed(gravity.body.label)
                        // 只有行星有解析高度场；卫星退化成"离地 = 离面"（不假装知道地形高）
                        val groundHeightM = planet?.let { terrainFieldOf(it)?.contactHeightM(up) } ?: 0.0
                        val longitudeText =
                            if (SurfaceGeo.hasDefinedLongitude(up)) {
                                String.format(Locale.US, "%.4f°", SurfaceGeo.longitudeDegrees(up))
                            } else {
                                "无定义（极点）"
                            }
                        " | 船位 纬度=${"%+.4f".format(Locale.US, SurfaceGeo.latitudeDegrees(up))}°" +
                            " 经度=$longitudeText" +
                            " 离地=${"%.1f".format(Locale.US, altitudeAboveSurfaceM - groundHeightM)}m" +
                            " 离面=${"%.1f".format(Locale.US, altitudeAboveSurfaceM)}m" +
                            " 接触面高=${"%.1f".format(Locale.US, groundHeightM)}m" +
                            " ${snapshot.readout.describe()}" +
                            " 模式=${surfaceMode.name} 接近阶段=${surfaceApproach.phase.name}"
                    }
                "窗外·归属 $owner 天体=${gravity.body.label}" +
                    " 半角=${"%.2f".format(Locale.US, gravity.halfAngleDegrees)}° 档位=$tierName" +
                    poseText
            }
        }
    }

    /**
     * 尝试把本帧交给 **T3 真几何地形**（切片 D 第一档：1 km 壳 + 顶点色 `UnlitMaterial`）。
     *
     * ## 接管判据（顺序，任何一步不满足就退回 T2）
     *
     * 1. 目标必须是**固体天体**（岩质行星 / 卫星）—— 气巨 / 冰巨 / 恒星 / 黑洞没有实体地表；
     * 2. 高度场可解析（[terrainFieldOf] 非空）；
     * 3. 视距够到地平线（[SurfaceDrawDistance.canUseTerrainBand]），否则地形块外缘会在天空里
     *    露一条"世界尽头"硬边（硬约束 3）。
     *
     * ## 第一档只验几何（不验片元着色）
     *
     * 这是 `t3-terrain-implementation-plan.md` §8 步 3 的口径：先把"锚点系 / `terrainRoot` /
     * 槽池"这三件与深度无关的事用顶点色验通，片元着色（切片 F）在下一档接。
     * 所以这里上传的是 [TerrainChunkMeshBuilder] 烘好顶点色的 [ChunkMesh]，材质是 `UnlitMaterial`。
     *
     * @param geometry 本帧物理半角最大的天体（与 T2 判据同源）
     * @param system 行星系
     * @param starDistanceAu 船到**主星**的距离（AU）。**不是** [SurfaceBandGeometry.distanceAu]
     *   （那个是眼到球心）；地表太阳平行光的强度只认前者 —— 混用在 1 AU 的行星上会得到
     *   `4e-5 AU`，强度直接顶到饱和上限（2026-11-24 实测日志：`主星=…4.2590e-05AU`）
     * @param deltaSeconds 距上一帧的秒数（[TerrainStreamer] 的令牌桶用）
     * @return `true` = 本帧已由地形块接管（调用方应直接返回，不再走 T2 窗面）
     */
    private fun advanceTerrainBand(
        geometry: SurfaceBandGeometry,
        system: PlanetarySystem,
        starDistanceAu: Double,
        deltaSeconds: Double,
    ): Boolean {
        val space = space ?: return false

        // 只接固体天体；气巨 / 冰巨（`GAS_GIANT` / `ICE_GIANT`）与恒星 / 黑洞直接退回 T2
        val body: BodyScale
        val field: TerrainHeightField?
        val bodyLabel: String
        val planet = geometry.planet
        val moon = geometry.moon
        when {
            planet != null -> {
                if (PlanetLanding.surfaceKindOf(planet) != PlanetSurfaceKind.ROCKY) {
                    logTerrainGateRejectOnce(
                        key = "非岩质/${planet.name}",
                    ) { "T3-GATE 退：${planet.name} 不是岩质（${PlanetLanding.surfaceKindOf(planet)}）" }
                    terrainTakeoverLatch.reset()
                    return false
                }
                val profile = PlanetLanding.profileOf(planet)
                body = PlanetLanding.bodyScaleOf(planet).copy(radiusM = profile.surfaceRadiusM)
                field = terrainFieldOf(planet)
                bodyLabel = planet.name
            }
            moon != null -> {
                val profile = PlanetLanding.profileOf(system.id, moon)
                body = PlanetLanding.bodyScaleOf(system.id, moon).copy(radiusM = profile.surfaceRadiusM)
                field = terrainFieldOf(system.id, moon)
                bodyLabel = "${system.id}/moon/${moon.name}"
            }
            else -> {
                logTerrainGateRejectOnce(
                    key = "非行星非卫星/${geometry.body.label}",
                ) { "T3-GATE 退：天体既不是行星也不是卫星（${geometry.body.label}）" }
                terrainTakeoverLatch.reset()
                return false
            }
        }
        val heightField =
            field ?: run {
                logTerrainGateRejectOnce(
                    key = "高度场为空/$bodyLabel",
                ) { "T3-GATE 退：高度场为空（$bodyLabel）" }
                terrainTakeoverLatch.reset()
                return false
            }

        val radiusM = body.radiusM
        // 锚点方向（**天体固定系**，径向**向外**）。必须用 `outwardDirectionUnit`：
        // `centerDirection` 是天球系"眼 → 球心"（T2 着色器要用它），拿它当地体固定系方向
        // 会把地形建到**镜像点**上 —— 2026-11-19 实测同一帧两个方向相差 6.4 km、
        // 地形高差 271.8 m，碰撞按真外法线把船刷到离地 100 m，画面里却仍在地面下（BUG-0138）。
        // 同一条约定见 `SurfaceContact.sample`（方向取"船位 − 球心"）与 `holdDistanceM`。
        val anchorDirection = geometry.outwardDirectionUnit
        // `sun phase` 的天顶真值：就是这一处锚点（T3 画的就是这一点，`sun phase` 要的是
        // "脚下这一点正午"）。放在这里而不是摆位路径里，冷启恢复停靠态时才不会退回初值。
        terrainSunZenithBody = anchorDirection
        // 眼在天体坐标系里的**带符号**高度（米）：盆地 / 海面以下为负，**不能**夹到 0。
        // 夹 0 会把"平均球面下 1,130 m 的船"当成"贴着平均球面"，锚点整片抬到地形上方
        // （2026-11-17「贴地整窗空白」的根因之一，见 `docs/bugs/BUG-00xx`）。
        val signedAltitudeM = geometry.distanceAu * METERS_PER_AU - radiusM
        // 脚下**接触面**高度（米，相对平均球面）：锚点摆位与锚点系的**同一个数**。
        // 有液态水海洋时水下按海面 0 m（`contactHeightM`）：停在洋面时锚点必须在海面，
        // 否则"离地"按海床算成 2 km、T3 视距判据（当前 100 km 上限）当场拒绝接管，
        // 窗外退回 T2 又没有这个半角档 —— 贴海洋面的窗会整片空白。
        val groundHeightM = heightField.contactHeightM(anchorDirection)
        // 脚下**原始地形**高度（米）：只进日志。水下时它是海床深度（与接触面差上千米），
        // 留着它才能在 T3-GATE 的诊断行里分辨"贴在海面"与"贴在海床"。
        val terrainHeightM = heightField.heightM(anchorDirection)
        // 眼离**脚下接触面**的高度（米）：LOD 选块、视距、锚点偏移只认这个量。
        // `eyeAltitudeM`（离平均球面）在地球上就是"海拔"，但玩家看到的是离地高度 ——
        // 两者差一个接触面高度，盆地差 1 km 量级、深海盆地差 2 km 以上。
        val eyeAboveGroundM = (signedAltitudeM - groundHeightM).coerceAtLeast(0.0)

        // 视距判据（硬约束 3）：不够到地平线就退回 T2，并清掉上一帧可能残留的地形块。
        // 必须用**离地**高度：100 km 视距上限约束的是"眼睛到地平线"，不是海拔。
        //
        // 2026-11-30 第四轮：**进带与留带用两个判据**（单向滞回）。上升穿过 545 m 时
        // `canUseTerrainBand` 当帧变假；若立刻收层，接管那一帧刚被 `hideSurfaceView`
        // 归零的 T2 窗面还在从 0 淡入 ⇒ 0.45 s 内两层都不满，观感是"窗外闪一下"。
        // 留带判据宽 3%（**视距**口径 ⇒ 高度上 6.1%，地球 545 → 578 m），把这条边沿变成单向的；退层本身另有交接（见下）。
        val gateOpen =
            SurfaceDrawDistance.canUseTerrainBand(radiusM, eyeAboveGroundM) ||
                (terrainPublishedLastFrame &&
                    SurfaceDrawDistance.canKeepTerrainBand(radiusM, eyeAboveGroundM))
        // 门外预装配带（甲，2026-11-30）：比接管带宽 `PRELOAD_REACH_MULTIPLE` 倍。
        // 带内**照常建块、上传**，只是不上屏 —— 门打开那一刻内环早已在槽位里，
        // 接管不用再等 12 s 的流送（BUG-0160 根因 F-b 的剩余部分）。
        val preloadOpen = SurfaceDrawDistance.inPreloadBand(radiusM, eyeAboveGroundM)
        // 本帧是否"只装不画"：在预装配带内、但还没到接管高度
        val preloadOnly = !gateOpen
        if (!gateOpen && !preloadOpen) {
            logTerrainGateRejectOnce(
                key = "视距不够/$bodyLabel",
            ) {
                "T3-GATE 退：视距不够 离地=${"%.1f".format(eyeAboveGroundM)}m " +
                    "接触面高=${"%.1f".format(groundHeightM)}m " +
                    "地形高=${"%.1f".format(terrainHeightM)}m " +
                    "代数=${"%.1f".format(signedAltitudeM)}m 半径=${"%.0f".format(radiusM)}m " +
                    "需要视距=${"%.0f".format(SurfaceDrawDistance.groundDrawDistanceM(radiusM, eyeAboveGroundM))}m " +
                    "预装配上沿=${"%.0f".format(SurfaceDrawDistance.preloadCeilingAltitudeM(radiusM))}m"
            }
            terrainSurfaceRig?.reset()
            // 视距不够是"地形真的不可用"（不是换 LOD 的抖动），所有权必须放下
            terrainTakeoverLatch.reset()
            terrainPreloadKey = null
            // 退层交接到此为止：已经出了预装配带，没有"继续留层"这条路了
            terrainExitHandoverSinceNanos = 0L
            terrainPublishedLastFrame = false
            // T3 没接管（视距不够 / 建件失败）：天空也一起收，退回 T2 窗面 + 球面代理
            space.hideSkyDome()
            space.hideCloudDome()
            space.hideCloudPuffs()
            space.hideSunDisk()
            space.hideAirDome()
            return false
        }

        // 装配 rig（惰性）：`universeWorld` 每次现取世界根，世界重建时 rig 自己重挂 `terrainRoot`
        val content = this.content ?: return false
        // 载体路径由调试开关决定（唯一入口 `DebugSwitches.terrainPath`）。两条路径的槽位数
        // 不同（36 / 64），所以**路径变了必须换一个 rig**：槽位池是构造时按数量建好的，
        // 不能热改。切换时先释放旧 rig（摘实体 + 关资源），下一帧按新路径重新装配。
        val desiredPath = DebugSwitches.terrainPath
        if (terrainSurfaceRig != null && terrainSurfaceRigPath != desiredPath) {
            runCatching { terrainSurfaceRig?.dispose() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "T3-RIG: 换路径释放失败 -> ${it.message}") }
            terrainSurfaceRig = null
            terrainSurfaceRigBodyLabel = null
            terrainSurfaceRigSunDirection = null
            terrainTakeoverLatch.reset()
            Log.i(TAG_EDITOR_HOST, "T3-RIG: 载体路径 → $desiredPath（旧 rig 已释放，重建槽位）")
        }
        val rig =
            terrainSurfaceRig
                ?: TerrainSurfaceRig(
                    content = content,
                    universeWorld = { space.sharedUniverseWorldRoot() },
                    buildScope =
                        terrainSurfaceRigBuildScope
                            ?: CoroutineScope(SupervisorJob() + Dispatchers.Default).also { terrainSurfaceRigBuildScope = it },
                    // 槽位数随路径：环带 36（4 环 × 9）、瓦片流 64（`TileBudget` 的先验值）。
                    slotCapacity =
                        if (desiredPath == TerrainPath.TILED) {
                            TileBudget.SLOT_CAPACITY_TARGET
                        } else {
                            TerrainStreamer.DEFAULT_SLOT_CAPACITY
                        },
                    // 切片 F1 组合根开关：null = 顶点色路径；非 null = 片元着色器路径。
                    shaderMaterialPath = TERRAIN_CHUNK_SHADER_PATH,
                    // 地形自阴影的唯一数据源（设计文档 §5）。产品行为 = 按 512 m 位移真烘；
                    // `horizon <度>` 调试指令可以临时换成常量图跑 B1 / B7 的 A/B。
                    horizonSource = terrainHorizonSource(),
                    terrainPath = desiredPath,
                ).also {
                    terrainSurfaceRig = it
                    terrainSurfaceRigPath = desiredPath
                }

        // 指向主星的方向（天体坐标）：光照、穹顶昼夜、T2 着色三处必须是同一个值
        val sunDirectionBody = surfaceBands.sunDirectionOf(geometry, cruiseStarDirection)
        // ## 太阳方向与天体身份必须分开处理（BUG-0169，2026-11-22）
        //
        // 第一性原理：**天体身份**（半径 / 高度场 / 种子）决定顶点布局，改了必须重建槽位；
        // **太阳方向**是外部光照场，只改"这一帧谁在照它"，几何与顶点色都不该动。
        // 旧实现把两者塞进同一个 `if`，于是 `sun phase` 一次调相就 `pool.close()` 36 块，
        // 贴地覆盖掉回飞行姿态约 5 s，逃逸圈跟着翻走。
        //
        // 现在的分工：
        // - 换天体 → [TerrainSurfaceRig.attach]（重建，必须 reset 所有权锁存，因为 `在画` 从 0 起）；
        // - 只换太阳 → [TerrainSurfaceRig.setSunDirection]（只重写 uniform，**不重建、不 reset**）；
        // - 顶点色降级路径把光照烘在顶点色里，没有 uniform 可改 → 只能走 attach
        //   （该路径仅在 bundle 加载失败时使用，见 `bakesLightIntoVertexColor`）。
        if (terrainSurfaceRigBodyLabel != bodyLabel) {
            // attach 现在**只开始装配**（清池 + 后台生成占位网格），真正建满由 update 每帧泵
            // （TerrainSurfaceRig.pumpPreparing，时间闸门）。返回 false 只剩防御性失败
            // （上下文缺失），不再代表"建满与否"（BUG-0049 第 19 次）。
            if (!rig.attach(body, heightField, sunDirectionBody)) {
                terrainSurfaceRigBodyLabel = null
                terrainSurfaceRigSunDirection = null
                terrainTakeoverLatch.reset()
                return false
            }
            terrainSurfaceRigBodyLabel = bodyLabel
            terrainSurfaceRigSunDirection = sunDirectionBody
            // 换天体 = 槽位全部重建（`在画` 从 0 起），所有权从"进"重新判
            terrainTakeoverLatch.reset()
        } else if (rig.applySunDirection(sunDirectionBody)) {
            // 只换了太阳（外部光照场）：片元路径在上面已就地重写 uniform —— 不重建、不 reset，
            // 贴地覆盖与逃逸圈朝向都保持不变（BUG-0169）。
            terrainSurfaceRigSunDirection = sunDirectionBody
            if (rig.bakesLightIntoVertexColor) {
                // 降级路径：光照烘死在顶点色里，重写 uniform 没用，只能重烘（整层重建一次）。
                if (!rig.attach(body, heightField, sunDirectionBody)) {
                    terrainSurfaceRigBodyLabel = null
                    terrainSurfaceRigSunDirection = null
                    terrainTakeoverLatch.reset()
                    return false
                }
                terrainTakeoverLatch.reset()
            }
        }

        // ---- 门外预装配（甲，2026-11-30）：只装不画 ----
        //
        // 走到这里说明在预装配带内。两条路必须分开：
        //
        // - `preloadOnly = true`（还没到接管高度）：**照常流式**（建块 + 上传），
        //   但 `setPublishingVisible(false)` 让 `pool.show()` 不生效 —— 画面仍由 T2 窗面负责。
        //   这里**不能**调 `setOwnershipActive(false)`：它会 `builtMeshes.clear()` 并清空流式记账，
        //   预上传的块会全部作废（2026-11-30 第一轮的教训）。
        // - `preloadOnly = false`（视距门已开）：`setPublishingVisible(true)` 把已经装好的
        //   全部块一帧内翻成可见，随后照常走上屏路径。
        //
        // 两个都幂等，每帧调也只会在状态变化时付一次代价。
        rig.setOwnershipActive(true)
        //
        // ---- 起飞侧退层交接（2026-11-30 第四轮）：新层先就位，旧层后退休 ----
        //
        // 只有"上一帧确实在上屏"才需要交接。判据是 T2 窗面这一帧的**覆盖度**
        // （`PortholeSpace.surfaceViewCoverage`）：CPU 四边形按斜坡淡入、GPU 窗面直接满强度、
        // 贴图还没建好时读 0。到 [TERRAIN_EXIT_COVERAGE] 才允许收地形，最多等
        // [TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS] 秒（超时说明窗面根本起不来，
        // 那时收掉地形与旧行为一致，不会卡死）。
        var holdTerrainForHandover = false
        if (preloadOnly && terrainPublishedLastFrame) {
            val nowNanos = System.nanoTime()
            if (terrainExitHandoverSinceNanos == 0L) {
                terrainExitHandoverSinceNanos = nowNanos
                Log.i(
                    TAG_EDITOR_HOST,
                    "T3-EXIT: 开始交接 天体=$bodyLabel 离地=${"%.1f".format(eyeAboveGroundM)}m " +
                        "（先把 T2 窗面盖上来，再收地形）",
                )
            }
            val coverage = space.surfaceViewCoverage()
            val waitedSeconds = (nowNanos - terrainExitHandoverSinceNanos) / 1_000_000_000.0
            holdTerrainForHandover =
                coverage < TERRAIN_EXIT_COVERAGE &&
                    waitedSeconds < TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS
            if (!holdTerrainForHandover) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "T3-EXIT: 交接完成 天体=$bodyLabel 窗面覆盖=${"%.2f".format(coverage)} " +
                        "等待=${"%.2f".format(waitedSeconds)}s 离地=${"%.1f".format(eyeAboveGroundM)}m",
                )
                terrainExitHandoverSinceNanos = 0L
            }
        } else if (!preloadOnly) {
            // 回到接管带：取消可能的交接（下降时门重新打开，旧层就是新层）
            terrainExitHandoverSinceNanos = 0L
        }
        rig.setPublishingVisible(!preloadOnly || holdTerrainForHandover)
        terrainPublishedLastFrame = !preloadOnly || holdTerrainForHandover

        // 锚点系：锚点落在**脚下地形面**上，所以 `anchorAltitudeM` 传的是地形高度
        // （相对平均球面，盆地里为负）。`terrainRoot` 的摆位用的是 `eyeAboveGroundM`，
        // 两者相减正好落在同一点 —— 传 0 会让块偏移与 `terrainRoot` 差一段地形高度。
        val frame =
            SurfaceFrame(
                anchorDirection = anchorDirection,
                bodyRadiusM = radiusM,
                anchorAltitudeM = groundHeightM,
            )
        val skyToStage = flight?.state?.value?.skyRotation ?: FlightQuat.IDENTITY
        // 窗外世界的视点 = **窗心**，不是眼睛（`PortholeSpace.nearestWindowCenterM` 的注释：
        // 比窗平面更近的内容会被 Portal 裁掉，按眼睛摆等于把地形摆进房间）。
        // 没有窗时退回眼睛，保持旧行为（至少不会崩）。
        val viewpointWorldM = space.nearestWindowCenterM() ?: currentEyePositionM()
        // 注视方向 = 指向球心（脚下）：让最近环优先加载脚下，而不是视野边缘。
        // 必须是**天体固定系**的下法线 = 外法线的反方向（`outwardDirectionUnit`，见 BUG-0138）。
        val viewDirectionBody = -geometry.outwardDirectionUnit

        // 声明"画面归这套地形"（与 `dropSurfaceOwnership` 的 `false` 成对）：
        // 只有真正走到要画的那一帧才允许上传 / 上屏。带外漏调的后果是"这一帧没画"，
        // 而不是"地形永久留在舱室里"（BUG-0127 的结构闸门）。
        rig.setOwnershipActive(true)
        val tick =
            rig.update(
                frame = frame,
                skyToStage = skyToStage,
                viewpointWorldM = viewpointWorldM,
                eyeAboveGroundM = eyeAboveGroundM,
                viewDirectionBody = viewDirectionBody,
                deltaSeconds = deltaSeconds,
                isTerrainEnabled = true,
            )
        // 全流程证据：地形分块流送（生成 / 上传 / 归还）。逐帧一行太贵，5 s 一行足够看出
        // "在画数是不是在涨"；接管那一刻另有一行 `GATE T3_TAKEOVER pass=true`。
        FlightTrace.lineThrottled(
            key = "t3.terrain.stream",
            intervalSeconds = 5.0,
            channel = TraceChannel.MODEL,
        ) {
            "T3 地形流送 天体=$bodyLabel 离地=${"%.1f".format(eyeAboveGroundM)}m ${tick.describe()}"
        }

        // ---- 预装配期到此为止：块已经在槽位里，但还没到接管高度 ----
        //
        // 必须**在**内容就绪门控之前返回：预装配带的语义是"装好但不画"，
        // 若继续往下走会 `setTerrainOwnedBody` + `hideSurfaceView`，
        // 那就是提前接管（旧 bug 的另一面）。
        if (preloadOnly) {
            // 门还没开就把"接管锁存"清掉：锁存一旦置上，下一次进带会绕过内容门控，
            // 0 块也判可接管 ⇒ 黑窗（BUG-0129）。预装配期每帧清是安全的，
            // 因为只有 `gateOpen` 那几帧才会读它。
            terrainTakeoverLatch.reset()
            logTerrainPreloadOnce(
                assembling = rig.isAssembling,
                bodyLabel = bodyLabel,
                eyeAboveGroundM = eyeAboveGroundM,
                radiusM = radiusM,
                rig = rig,
                resident = tick.residentChunkCount,
                planned = tick.wantedChunkCount,
            )
            return false
        }

        // ---- 内容就绪门控（2026-11-18：黑窗 / "穿模看到深空"的根因）----
        // 地形还在装配或第一批块还没上传时，**不能**宣告接管：接管会同时
        // 跳过球面代理（`setTerrainOwnedBody`）并收起 T2 窗面（`hideSurfaceView`），
        // 若此时可画的块数不足内环一圈，窗外就只剩星点。判据与 9 这个数的理由见
        // `TerrainTakeoverGate`（那里是可单测的纯函数，不在本类里再写一遍阈值）。
        //
        // 2026-11-21（BUG-0160 根因 D）：门控只管**第一次**接管。接管之后由
        // `TerrainTakeoverLatch` 守住 —— 下降换 LOD 时 `在画` 会在 8↔9 之间抖，
        // 旧写法（每帧重新判 `canTakeOver`）每抖一次就整层退回 T2，实测一次停靠跳 5 次。
        if (!terrainTakeoverLatch.update(tick.residentChunkCount, tick.wantedChunkCount)) {
            logTerrainGateRejectOnce("content-not-ready") {
                "T3-GATE 退：地形未就绪 已上屏=${tick.residentChunkCount}/" +
                    "${TerrainTakeoverGate.requiredResidentChunks(tick.wantedChunkCount)} " +
                    "计划=${tick.wantedChunkCount} 离地=${"%.1f".format(eyeAboveGroundM)}m" +
                    "（本帧继续画 T2 / 球面代理，避免黑窗）"
            }
            return false
        }

        // ---- 出舱交接单（`P4-D6d`）：就录本帧 rig 正在用的那一份 ----
        // 时机：内容门控之后。此时 `heightField` / `body` / `sunDirectionBody` / `skyToStage`
        // 全部是本帧真正画出去的那一组；字段只被出舱指令读一次（单一写者）。
        lastSurfaceHandover =
            SurfaceHandover(
                bodyLabel = bodyLabel,
                body = body,
                surfaceKind = PlanetSurfaceKind.ROCKY,
                field = heightField,
                anchorDirection = frame.anchorDirection,
                groundHeightM = groundHeightM,
                sunDirectionBody = sunDirectionBody,
                skyToStage = skyToStage,
                // 地表太阳平行光的三个量：与舱内那盏灯（`updateSystemLight`）同源，
                // 都取本帧这颗主星的读数 —— 两处各算一套必然让"舱内亮度"与"地表色温"分叉。
                // 距离必须用 `starDistanceAu`（船→主星），不能用 `geometry.distanceAu`（眼→球心）。
                starTemperatureK = system.centerTemperatureK,
                starLuminositySolar = system.centerLuminositySolar,
                starDistanceAu = starDistanceAu,
                // 本轮机头恒朝 Stage −Z（`design/egress.md` §1.4）
                shipYawRadians = 0f,
                playerCount = 1,
                capturedAtNanos = System.nanoTime(),
            )

        // 地面天空（切片 H）：地平线以上是大气散射，以下也是同色 —— 于是地形块的
        // **边缘不再是"世界尽头"**，它被雾拉到与天空同色（`AtmosphereSky` 的文件头）。
        //
        // 用 `groundSkyLook` 而不是 `GroundSkyOrientation.rotation`：大气是轴对称的，
        // 没有"星空朝向"可言；那份带 `BodyFromSky` 叙事姿态的旋转只给星点 / 银河带用。
        val atmosphere = AtmosphereProfile.of(body)
        val look =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = sunDirectionBody,
                skyToStage = skyToStage,
                hasAtmosphere = body.hasAtmosphere,
                // 火星（ARID）的白天是暖尘色，不能沿用写死的地球蓝（2026-11-18 缺陷）
                daySky = GroundSkyPalette.daySkyOf(body.climate),
                // 云感知（W7）：阴天穹顶与环境光一起压暗去饱和（与出舱态同一个参数）
                cloudCoverage01 = atmosphere.cloudCoverage01,
                // 逐通道天顶份额（V3）：与地表 Stage 同一份（`GroundSkyLook.zenithShares`）
                profile = atmosphere,
            )
        // 贴地天空层半径（BUG-0217）：舱内这档天球半径是 1000 m（穹顶 980 m），而地形块
        // 画到 `rig.viewDistanceM`（贴地 5 m 时约 1.8 km）—— 同一条"加法层比地形近就会压
        // 在路面上"的不变式在**窗内**同样成立，所以先把四层穹顶推到地形之外再画。
        // 与地表 Stage 共用同一个纯函数（`SurfaceSkyDistance`），不另立口径。
        space.setSkyLayerRadiusM(SurfaceSkyDistance.layerRadiusM(rig.viewDistanceM).toFloat())
        space.showSkyDome(
            model = surfaceBands.ensureAtmosphereDome(portholeSkyRadiusM, look.zenithShares),
            rotation = look.enuToStage,
            // 地平线色：夜面按"有没有大气"分成气辉 / 真空两档（BUG-0161 的唯一判据）
            red = look.horizon.red,
            green = look.horizon.green,
            blue = look.horizon.blue,
        )

        // 体积云（阶段 1.3，模拟器版）：与天空穹顶同一个 ENU → Stage，另一个**透明**球。
        // 云基色 = 白昼云白 × 昼夜因子，与天空穹顶同一时刻亮 / 暗（见 CloudLayer.cloudBaseColor）。
        // 材质基色只承担"方位无关"的那一半：白昼亮度与昼夜／大气；顶点色承担
        // 不透明度（alpha）与天顶光下的自阴影亮度（RGB），见 CloudDomeShading。
        val sunUp = AtmosphereSky.sunUp(sunDirectionBody, frame.up)
        val cloudColor = CloudLayer.cloudBaseColor(body.hasAtmosphere, sunUp)
        // 后台烘焙：还没烘好时返回 null（主线程不再冻 2.7 s），这时把云穹顶藏起来，
        // 天空穹顶照常画 —— 见 SurfaceBandAssembly.ensureCloudDome 的实测数据。
        val cloudDomeModel =
            surfaceBands.ensureCloudDome(
                skyRadiusM = portholeSkyRadiusM,
                seed = body.seed,
                // 与 T2 着色器同一个云量：否则贴地前后云多寡会跳
                coverage =
                    PlanetAppearanceSource
                        .appearanceOf(PlanetSurfaceKind.ROCKY, body)
                        .cloudCoverage,
                // 换基：穹顶顶点是当地 ENU，云场方向是天体坐标系
                frame = frame,
                deck = CloudDeck.of(atmosphere),
            )
        if (cloudDomeModel == null || !cloudDomeVisible) {
            space.hideCloudDome()
        } else {
            space.showCloudDome(
                model = cloudDomeModel,
                rotation = look.enuToStage,
                red = cloudColor.red,
                green = cloudColor.green,
                blue = cloudColor.blue,
            )
        }

        // 云团粒子层（"穹顶 + 粒子"混合方案）：几百片软边四边形，补掉底云"方块边"。
        // 它与底云共用种子 / 云量 / 落点格，所以两条烘焙同时起、同时到；图集贴图走预热，
        // 还没建好时 showCloudPuffs 返回 false（底云照常在画，不会出现空天）。
        val cloudPuffModel =
            surfaceBands.ensureCloudPuffs(
                skyRadiusM = portholeSkyRadiusM,
                seed = body.seed,
                coverage =
                    PlanetAppearanceSource
                        .appearanceOf(PlanetSurfaceKind.ROCKY, body)
                        .cloudCoverage,
                frame = frame,
                deck = CloudDeck.of(atmosphere),
            )
        if (cloudPuffModel == null || !cloudDomeVisible || !cloudPuffsVisible) {
            space.hideCloudPuffs()
        } else {
            space.showCloudPuffs(
                model = cloudPuffModel,
                rotation = look.enuToStage,
                red = cloudColor.red,
                green = cloudColor.green,
                blue = cloudColor.blue,
            )
        }

        // 空气透视层：云前面那段空气（`AerialPerspective`）。必须**最后 show** ——
        // 半径 0.25 档比云穹顶与云团都靠内，"远 → 近"排序会把它画在所有云之后。
        // 基色取 horizon（与天空穹顶同一个值）：这一层"空白天区逐像素不变"的恒等性质全靠它。
        // 整体不透明度写昼夜因子：夜里整层退场，否则气辉底光会把星星洗灰。
        // 可见性不跟云联动：晴空处这一层等于没画（恒等），独立开关才能做恒等性 A/B。
        val airDomeModel =
            surfaceBands.ensureAirDome(
                skyRadiusM = portholeSkyRadiusM,
                seed = body.seed,
                frame = frame,
                zenithShares = look.zenithShares,
                profile = atmosphere,
                deck = CloudDeck.of(atmosphere),
            )
        if (airDomeModel == null || !airDomeVisible) {
            space.hideAirDome()
        } else {
            space.showAirDome(
                model = airDomeModel,
                rotation = look.enuToStage,
                red = look.horizon.red,
                green = look.horizon.green,
                blue = look.horizon.blue,
                opacity = AtmosphereSky.dayFactor(body.hasAtmosphere, sunUp).toFloat(),
            )
        }

        // 太阳盘（Phase 2.2）：太阳本体，与云穹顶同一个 ENU → Stage 骨架的加法面片。
        // 方向 = sunDirectionBody 投到当地 ENU 基；亮度随 sunUp 起落，地平线以下隐藏。
        // 太阳盘是光球本身，与有无大气无关（月球白昼照样有太阳盘，只是没有散射天光）。
        val sunEnu =
            Vec3(
                DoubleVec3.dot(sunDirectionBody, frame.east).toFloat(),
                DoubleVec3.dot(sunDirectionBody, frame.north).toFloat(),
                DoubleVec3.dot(sunDirectionBody, frame.up).toFloat(),
            ).normalized()
        val sunDiskBrightness = SunDisk.brightness(sunUp)
        if (sunDiskBrightness > 0f) {
            // 半角按**真实角径**现算（V7）：主星半径 × 星体距离，与 T1 / T2 同一个函数。
            // 固定 0.267° 会把 1.52 AU 的火星太阳画大 52%（火星物理半角只有 0.175°）。
            val starRadiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
            val sunHalfAngleDeg = SunAngularSize.halfAngleDegreesOfAu(starRadiusAu, starDistanceAu)
            space.showSunDisk(
                directionEnu = sunEnu,
                rotation = look.enuToStage,
                halfAngleDeg =
                    if (sunHalfAngleDeg > 0f) sunHalfAngleDeg else SunDisk.HALF_ANGLE_DEG,
                red = SunDisk.DISK_COLOR_RED * sunDiskBrightness,
                green = SunDisk.DISK_COLOR_GREEN * sunDiskBrightness,
                blue = SunDisk.DISK_COLOR_BLUE * sunDiskBrightness,
            )
        } else {
            space.hideSunDisk()
        }
        // 全流程证据：贴地带四层装饰（天空穹顶 / 云穹顶 / 云团 / 太阳盘）各自画没画。
        // 这四层任何一层"该画却没画"都会让窗外看起来像"贴地失败"，而 T3-GATE 是绿的。
        noteRenderVisibility(
            skyDome = true,
            cloudDome = cloudDomeModel != null && cloudDomeVisible,
            cloudPuffs = cloudPuffModel != null && cloudDomeVisible && cloudPuffsVisible,
            sunDisk = sunDiskBrightness > 0f,
            label = bodyLabel,
        )

        // 星空层朝向（切片 H，R-T3-4）：当地地平线基 + 天体基准姿态。
        // 有大气时白天被散射穹顶淹掉、夜里照常可见；无大气（月球）则星空直下地平线。
        // `R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky`，`StageFromENU` 复用 `look.enuToStage`
        // （与地形块同一个旋转，见 `GroundSkyOrientation` 文件头"不许各算一份"）。
        space.setGroundSkyOrientation(
            GroundSkyOrientation.rotation(
                look.enuToStage,
                GroundSkyOrientation.enuFromBody(frame.east, frame.north, frame.up),
                GroundSkyOrientation.bodyBaseAttitude(body.seed),
            ),
        )

        // 诊断日志（节流）：有活动（生成/上传/归还）即打，或每 60 帧打一次心跳。
        // 目的：定位"贴地后槽位占用=0"到底卡在生成、上传还是根本没进 update。
        // 2026-11-17 追加「上Stage / 窗外·上」两项（BUG-0123 §13）：24 块在画、上传 0 失败、
        // 片元纯洋红却一个像素都没有 —— 必须先确定"窗朝哪儿"，再看地形摆到了哪一侧。
        // `上Stage` = ENU 的 +Z 经 `enuToStage` 转到 Stage（真上方向）；`窗外·上` =
        // 眼→窗心 与它���点积（+1 仰视天顶 / 0 平视 / −1 俯视地面）。
        val upStage = look.enuToStage.rotate(Vec3(0f, 0f, 1f))
        // 「地法线Stage」= `R·当地天顶`，**不经过** `enuToStage` 的 ENU 复合链。
        // 为什么单独一项（BUG-0148 第 2 次复现）：地形块与星空都只乘 `skyRotation`，
        // 所以"地面到底在脚下还是头顶"的权威读数是这一项；`上Stage` 还掺了 ENU→Stage 的
        // 复合（`enuFromBody` 的方向约定），两者不一致时先信这一项。
        val groundNormalStage =
            skyToStage.rotate(
                Vec3(frame.up.x.toFloat(), frame.up.y.toFloat(), frame.up.z.toFloat()),
            )
        lastGroundUpStage = upStage
        lastGroundNormalStage = groundNormalStage
        val outwardWindow = (viewpointWorldM - currentEyePositionM()).normalized()
        terrainDebugFrameCounter++
        // 节流（2026-11-30 第二轮）：预装配 + 低空细化期**每帧都有** build/upload/eviction，
        // 旧条件会在下降段刷出 20 行/秒的巨型行，把 logcat 环形缓冲冲掉 —— 于是"接管发生在
        // 多高"这类真正要看的行反而读不到（实测 60 s 后缓冲里只剩 T3-DIAG）。
        // 现在：有活动时最多 5 帧一行；没活动时 60 帧一行心跳。
        val activeThisFrame = tick.builds.isNotEmpty() || tick.uploads.isNotEmpty() || tick.evictions.isNotEmpty()
        if ((activeThisFrame && terrainDebugFrameCounter % 5L == 0L) || terrainDebugFrameCounter % 60L == 0L) {
            Log.i(
                TAG_EDITOR_HOST,
                "T3-DIAG 帧=$terrainDebugFrameCounter 离地=${"%.2f".format(eyeAboveGroundM)}m " +
                    "接触面高=${"%.1f".format(groundHeightM)}m " +
                    "地形高=${"%.1f".format(terrainHeightM)}m " +
                    "代数=${"%.2f".format(signedAltitudeM)}m 半径=${"%.0f".format(radiusM)}m " +
                    "距心=${"%.1f".format(geometry.distanceAu * METERS_PER_AU)}m " +
                    "视点=(${"%.2f".format(viewpointWorldM.x)},${"%.2f".format(viewpointWorldM.y)},${"%.2f".format(viewpointWorldM.z)}) " +
                    "上Stage=(${"%.2f".format(upStage.x)},${"%.2f".format(upStage.y)},${"%.2f".format(upStage.z)}) " +
                    "地法线Stage=(${"%.2f".format(groundNormalStage.x)},${"%.2f".format(groundNormalStage.y)},${"%.2f".format(groundNormalStage.z)}) " +
                    "窗外·上=${"%.3f".format(Vec3.dot(outwardWindow, upStage))} " +
                    // 太阳·地法线 = sin(太阳高度角)（1 = 正午 / 0 = 地平线 / 负 = 夜面）。
                    // 为什么必须有这一项（BUG-0123 §16.4）：环境光 0.30 是**逐像素均匀**的，
                    // 夜里太阳项为 0 时，着色器无论细节多强都只能画出一块平色 ——
                    // 没有这条读数就无法区分"细节幅度太小"和"这一面根本没直射光"。
                    "太阳·地法线=${"%.2f".format(AtmosphereSky.sunUp(sunDirectionBody, frame.up))} " +
                    // 穹顶基色 = 地形雾的饱和目标（**同一份值**）。BUG-0161 的判据就落在这里：
                    // 有大气夜面必须显著亮于真空夜面，且两者都不能是白昼色。没有这条读数时
                    // 只能对着截图猜"窗户里那块蓝到底是天还是海"（2026-11-21 实测踩过）。
                    "天空=(${"%.3f".format(look.horizon.red)},${"%.3f".format(look.horizon.green)}," +
                    "${"%.3f".format(look.horizon.blue)}) 大气=${if (body.hasAtmosphere) "有" else "无"} " +
                    "锚向=${frame.anchorDirection.describe()} ${tick.describe()} ${rig.describe()}",
            )
        }

        surfaceBandReadout =
            "T3贴地 天体=${geometry.body.label} 离地=${"%.1f".format(eyeAboveGroundM)}m " +
                "计划=${tick.wantedChunkCount} 常驻=${tick.pinnedChunkCount} 在画=${tick.residentChunkCount} " +
                rig.describe()

        // 隐藏 T2 窗面四边形：地形块接管画面。四边形仍留作降级（R-T3-1 的中间态），但此刻不画。
        // 顺序不能换：先声明"这颗天体归 T3"，再收窗面 —— `hideSurfaceView` 会清掉 T2 的
        // 交接标记，若先收后声明，中间这一帧代理球会被建出来（并一直留到下一帧重建）。
        space.setTerrainOwnedBody(geometry.body.label)
        space.hideSurfaceView()
        if (flowT3Label != bodyLabel) {
            flowT3Label = bodyLabel
            // 全流程证据：T3 真几何地形接管（"贴地后窗外到底是谁在画"的最终答案）。
            // 只在**接管边沿**打一行：这段每帧都走，逐帧打会在贴地时刷出 80 行/秒，
            // 把 FLOW 阶段行挤出 logcat 环形缓冲（本脚本读不到 SURFACE_APPROACH 就是这么丢的）。
            FlightTrace.gate("T3_TAKEOVER", true) {
                "天体=$bodyLabel 离地=${"%.1f".format(eyeAboveGroundM)}m" +
                    " 计划=${tick.wantedChunkCount} 常驻=${tick.pinnedChunkCount}" +
                    " 在画=${tick.residentChunkCount} 半径=${"%.0f".format(radiusM)}m"
            }
            FlightTrace.line(TraceChannel.RENDER) {
                "T3 地形登台 天体=$bodyLabel 离地=${"%.1f".format(eyeAboveGroundM)}m" +
                    " 在画=${tick.residentChunkCount}/${tick.wantedChunkCount}" +
                    " 阶段=${flowWatchdog.stage?.token ?: "?"}"
            }
        }
        // 接管成功 = 上一段"被拒"结束：清掉签名，下一次被拒（换天体 / 掉出视距）会重新打一行
        terrainGateRejectKey = null
        // 预装配签名同清：起飞爬升再次进入预装配带时要能重新打一行"装配中"
        terrainPreloadKey = null
        return true
    }

    /**
     * T3 建带被拒时打一行日志，**只在原因变化时**打。
     *
     * `advanceTerrainBand` 每帧调用；不节流时"视距不够"会在 25 km 悬停时刷出 30 行/秒，
     * 把 `SURFACE-GATE` / `SURFACE-EXIT` 这类真正要看的行淹掉（BUG-0128 同一类问题）。
     *
     * @param key 原因签名（换原因 / 换天体才算一次新的拒绝；**不要**把高度等逐帧变化的量放进 key）
     * @param message 日志正文的**惰性**构造：只在真正打日志时才格式化（正常帧不产生字符串开销）
     */
    private fun logTerrainGateRejectOnce(
        key: String,
        message: () -> String,
    ) {
        if (terrainGateRejectKey == key) return
        terrainGateRejectKey = key
        // 全流程证据：T3 没接管的原因（视距 / 非岩质 / 内容未就绪 / 高度场为空）
        FlightTrace.gate("T3_TAKEOVER", false) { "原因=$key 阶段=${flowWatchdog.stage?.token ?: "?"}" }
        Log.i(TAG_EDITOR_HOST, message())
    }

    /**
     * 门外预装配的一行日志，**只在状态变化时**打（`天体 + 装完没有`）。
     *
     * 预装配期每帧都会走 `!gateOpen` 分支；逐帧打会刷出 60 行/秒，
     * 与 [logTerrainGateRejectOnce] 同一类刷屏问题（BUG-0128）。
     *
     * 读法：`状态=装配中` 表示槽位还在建（下探到接管高度前要等它变 `已装好`）；
     * `状态=已装好` 表示视距门一开就能直接流式，不再等装配。
     *
     * @param assembling `true` = 仍在装配（[TerrainSurfaceRig.pumpAssemblyOnly] 的返回值）
     * @param bodyLabel 天体标签（日志与签名都用它）
     * @param eyeAboveGroundM 眼离脚下接触面的高度（米）
     * @param radiusM 天体半径（米）：只用来算"预装配上沿 / 接管高度"两个对照读数
     * @param rig 本帧的载体（只读 `describe()`）
     */
    private fun logTerrainPreloadOnce(
        assembling: Boolean,
        bodyLabel: String,
        eyeAboveGroundM: Double,
        radiusM: Double,
        rig: TerrainSurfaceRig,
        resident: Int,
        planned: Int,
    ) {
        val state = if (assembling) "装配中" else "已装好"
        // 签名里带"在画是否已达到接管门槛"：这一位会让日志从"装配中"变成"已装好"，
        // 是"门一开能不能立刻接管"的直接判据（没有它只能靠 5 s 一行的流送行反推）。
        val ready = resident >= TerrainTakeoverGate.requiredResidentChunks(planned) && planned > 0
        val key = "$bodyLabel/$state/${if (ready) "就绪" else "未就绪"}"
        if (terrainPreloadKey == key) return
        terrainPreloadKey = key
        Log.i(
            TAG_EDITOR_HOST,
            "T3-PRELOAD 天体=$bodyLabel 状态=$state 在画=$resident/$planned " +
                "（接管需 ${TerrainTakeoverGate.requiredResidentChunks(planned)}）" +
                " 离地=${"%.1f".format(eyeAboveGroundM)}m " +
                "预装配上沿=${"%.0f".format(SurfaceDrawDistance.preloadCeilingAltitudeM(radiusM))}m " +
                "接管高度=${"%.0f".format(
                    SurfaceDrawDistance.altitudeForHalfAngleM(
                        SurfaceDrawDistance.groundCeilingAngleRad(radiusM),
                        radiusM,
                    ),
                )}m 半径=${"%.0f".format(radiusM)}m " +
                "（门外只装不画，画面仍是 T2 窗面）${rig.describe()}",
        )
    }

    /**
     * 读数：主星方向与"眼正下方那一点"外法线的夹角余弦（1 = 正午，0 = 晨昏线，负 = 夜面）。
     *
     * 只用于回读"地面为什么黑"：T2 的着色完全由这个余弦决定，而它过去是常量
     * （`sunDirectionBody` 的默认值没被覆盖，见 [surfaceSunDirectionOf]）。
     *
     * 眼睛在子星点正上方 ⇒ 该点的外法线 ≈ 视线反方向（`-centerDirectionUnit`）。
     *
     * @param geometry 本帧该天体的几何（提供真实光源方向）
     * @param painter 本帧的着色器（提供视线方向）
     * @return 形如 `0.93(日面)`；光源方向缺失时返回 `缺(退回常量)`
     */
    private fun handleWarpExit(session: FlightSession) {
        // 先取空四条队列：都没有就直接返回，别去读状态（本帧可能只是刷新帧）
        val arrivals = session.drainArrivals()
        val voidExits = session.drainVoidExits()
        val waypoints = session.drainWaypoints()
        val passedBy = session.drainPassedBy()
        if (arrivals.isEmpty() && voidExits.isEmpty() && waypoints.isEmpty() && passedBy.isEmpty()) {
            return
        }
        // 每条记录自带**抵达那一刻**的停靠姿态；不要改用 session.state.value ——
        // 油门没松时本帧剩下的子步会重新加速，帧末速度已经不是"到站那一刻"的了
        for (record in arrivals) showArrivalOf(record)
        // 航点（团 / 星系）：不落点、不停靠，只是"降一档 + 换锁定到下一级子结构"。
        // 抖动手感由 `updateShake` 按 `TierShiftReason.WAYPOINT_DESCENT` 触发（TIER_SHIFT），
        // 这里只留一行日志 —— 画面外的证据只能靠日志（KB C20）
        for (waypoint in waypoints) logWaypointDescent(waypoint)
        // 飞越（缺口 #7）：到了但这一级无处可落 —— 不停靠、**不换天**，只放开锁定继续飞。
        // 所以这里只写日志，后面那段 `applySkyProfileOf` 也不能为它触发（见下面的 when）。
        for (record in passedBy) logPassedBy(record)
        // 退出跃迁的"减速抖动"（AC 幅频）与天体放大同帧开始。放在这里而不是 `updateShake`
        // 里是因为本帧后面还会记一次"档位切到超巡"，那会覆盖掉这次抖动 —— 见 `updateShake`
        if (arrivals.isNotEmpty()) pendingArrivalShake = true
        // 空中退出排在抵达之后处理：它只会发生在"已经在跃迁途中"的时候，
        // 与抵达不可能是同一条路径（抵达会清掉目标并重新充能，充能要 3 s）
        for (record in voidExits) {
            showVoidExitOf(record, session.warpTarget())
            flowStage(
                FlowStage.WARP_TRANSIT,
                "VOID_EXIT",
                "空中退出 层级=${record.location}",
            )
        }
        // 层级链打一行：HUD 上的"所在 团 / 星系 / 行星系 / 星体"就是这一份，
        // 进不了画面时（KB C20）靠这行判断"到站后层级有没有跟上"
        val locationChain = buildLocationChain(session.location)
        Log.i(TAG_EDITOR_HOST, "LOCATION-CHAIN: ${locationChain.readout}")
        // 全流程证据：层级是"到站后我在哪"的唯一权威，锚点与窗外天体都按它取数
        flowStage(
            FlowStage.WARP_ARRIVE,
            "LOCATION_CHAIN",
            "层级=${session.location.describe()} 链条=${locationChain.readout}",
        )
        // 层级变了就可能换窗外剖面：抵达 = 进了某个星系（母星系档），
        // 航点 = 进了团 / 换个星系（剖面跟着层级链走），空中退出 = 回到虚空。
        // **飞越不在这张表里**：它层级不变，换天就是错的（缺口 #7 的"未换天"）。
        when {
            arrivals.isNotEmpty() -> applySkyProfileOf(session, "抵达")
            waypoints.isNotEmpty() -> applySkyProfileOf(session, "航点下潜")
            voidExits.isNotEmpty() -> applySkyProfileOf(session, "空中退出")
            // 只有飞越：什么都不换，只写一行日志（已在上面写过）
            else -> Unit
        }
    }

    /**
     * 飞越的一行日志：到了航点，但这一级没有可用下一级。
     *
     * 与"错过（`MISSED`）"要能区分开：错过是充能没完成、飞船一步都没走；
     * 飞越是**真的到了**那一层、只是无处可落 —— 所以它不换天、不改层级。
     *
     * @param record 飞越记录（`FlightSession.drainPassedBy` 的产物）
     */
    private fun logPassedBy(record: PassedByRecord) {
        flowStage(
            FlowStage.WARP_ARRIVE,
            "PASSED",
            "飞越=${record.arrived.name} 层级=${record.arrived.kind}" +
                " 所在=${record.location} 原因=${record.reason}（未换天）",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-ARRIVE: 飞越 ${record.arrived.name}（${record.arrived.kind}）" +
                " · 未换天 层级=${record.location} · 原因 ${record.reason}",
        )
    }

    /**
     * 航点下潜的一行日志（团 → 星系 → 行星系）。
     *
     * 航点不落点、不换天体层，所以画面上唯一的变化是"降了一档 + 窗外在换天"。
     * 这几件事写在一行里，事后才能判断"到底降到了哪一档、锁的是谁"。
     *
     * @param record 航点记录（`FlightSession.drainWaypoints` 的产物）
     */
    private fun logWaypointDescent(record: WaypointRecord) {
        flowStage(
            FlowStage.WARP_ARRIVE,
            "WAYPOINT",
            "到达=${record.arrived.name}(${record.arrived.kind})" +
                " 下一级=${record.nextTarget.name}(${record.nextTarget.kind})" +
                " 档位=→${record.nextTier.titleEn} 原因=${record.reason}",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-WAYPOINT: 到达 ${record.arrived.name}（${record.arrived.kind}）" +
                " → 下一级 ${record.nextTarget.name}（${record.nextTarget.kind}）" +
                " · 档位降到 ${record.nextTier.titleZh}" +
                " · 速度 ${"%.1f".format(record.state.velocity.forwardKmPerSecond)} km/s" +
                " · 原因 ${record.reason}",
        )
        // TRACE-PROBE(P17) 航点降档（团 → 星系 → 行星系）。
        FlightTrace.event(TraceChannel.WARP, TraceCounters.WARP_WAYPOINT) {
            "航点降档 ${record.arrived.name}(${record.arrived.kind})" +
                " → ${record.nextTarget.name}(${record.nextTarget.kind})" +
                " 档位=→${record.nextTier.titleEn} 速度=%.3e km/s 原因=${record.reason}"
                    .format(Locale.US, record.state.velocity.forwardKmPerSecond)
        }
    }

    /**
     * 按**所在层级**切换窗外剖面（母星系档 ⇄ 程序化档 ⇄ 虚空档）。
     *
     * ## 什么时候会变
     *
     * 只有三处会改 `WarpLocation`：抵达（落进某个星系的行星系）、空中退出（截断层级）、
     * 盘外边界（飞出星系盘 → 团内虚空）。前两处挂在 `handleWarpExit` 的收尾，
     * 第三处由 `advanceGalaxyBoundary` 自己调用（越界不入队，没有记录可等）。
     * 剖面是**层级**的属性，飞船在同一个层级里怎么飞都不换天。
     *
     * ## 为什么也走背景闪光
     *
     * 换剖面要同时改四样东西：底图（母星系全景 ↔ 程序化天图 ↔ 黑）、星点层（显示 ↔ 关闭）、
     * 深空亮度（×1.0 ↔ ×1.6）、深空层 / 团成员星系层（显示 ↔ 关闭 ↔ 显示）。
     * 其中"底图 + 星点"是同帧可见的突变，露出来就是"天闪了一下"。
     * 复用阶段 B 的闪光壳（抬盖 0.12 s → 换 → 揭盖 0.18 s）比另做一套淡入便宜。
     *
     * ## 上一轮还没走完怎么办
     *
     * 0.3 s 窗口内两次事件（罕见，但调试钻取的压缩帧会）→ 第二次直接立即执行。
     * 剖面是**当前层级**的真相，晚 0.3 s 生效比"停在错的剖面"好。
     *
     * @param session 飞行会话（只读 [FlightSession.location]）
     * @param reason 触发来源（`开局` / `抵达` / `空中退出` / `盘外边界`），只进日志
     * @param flashSwap 是否用白闪盖住换剖面那一帧；疾驰档进出**不用**（那一段本来没有天球，
     *   白闪反而会把"速度感"剪成一次跳跃）
     */
    private fun applySkyProfileOf(
        session: FlightSession,
        reason: String,
        flashSwap: Boolean = true,
    ) {
        val profile = skyProfileOf(session.location, warpShear = warpShearActive)
        // 程序化档的天图是"这一片天"的全部内容，换个星系就必须换一张：
        // 所以判重不能只比剖面，还要比它对应的星系 id
        val proceduralGalaxyId =
            if (profile.usesProceduralBackdrop) session.location.galaxyId else null
        val previous = appliedSkyProfile
        if (profile == previous && proceduralGalaxyId == appliedProceduralGalaxyId) return
        appliedSkyProfile = profile
        appliedProceduralGalaxyId = proceduralGalaxyId
        // 烘焙是秒级 CPU 活：请求要**在闪光之前**发出，那 0.3 s 也能白赚一段。
        // 程序化档走"进入点订单"（键含半径 / 高度桶），与天球跟随的基线是同一个点
        proceduralGalaxyId?.let { GalaxySkyTextureCache.request(GalaxySkyBakeOrder.entry(it)) }
        // 非程序化档没有跟随：偏航必须当场复位，否则进虚空后银河带还歪着上一次的方位角
        if (!profile.usesProceduralBackdrop) {
            skyFollow.leave()
            space?.setGalaxyBandYaw(0f)
        }
        // 开局本来就是母星系档：窗外那张贴图已经绑好了，再闪一次只是白闪 0.3 s
        if (previous == null && profile == SkyProfile.HOME) {
            Log.i(TAG_EDITOR_HOST, "SKY-PROFILE: 开局为${profile.label}（$reason）")
            return
        }
        val galaxies = if (profile == SkyProfile.VOID) voidGalaxiesOf(session.location) else emptyList()
        val apply = { applySkyProfileNow(profile, galaxies, proceduralGalaxyId) }
        // 疾驰档进出不用白闪：那一段窗外本来没有天球，白闪会把"速度感"剪成一次跳跃
        val accepted = if (flashSwap) requestSkySwap(apply = apply) else false
        if (!accepted) apply()
        Log.i(
            TAG_EDITOR_HOST,
            "SKY-PROFILE: ${previous?.label ?: "-"} -> ${profile.label}（$reason）" +
                " 所在=${session.location.describe()} 团成员星系=${galaxies.size}" +
                " 天图星系=${proceduralGalaxyId ?: "-"} " +
                "闪光切换=$accepted 深空亮度=×${"%.2f".format(profile.deepSkyBrightnessScale)}",
        )
        // TRACE-PROBE(P01) 背景天空球（窗外剖面）切换：这是"切换了几次背景天空球"的计数点。
        FlightTrace.event(TraceChannel.SKY, TraceCounters.SKY_PROFILE_SWITCH) {
            "剖面 ${previous?.label ?: "-"} → ${profile.label} 原因=$reason " +
                "所在=${session.location.describe()} 团成员星系=${galaxies.size} " +
                "天图星系=${proceduralGalaxyId ?: "-"} 闪光切换=$accepted"
        }
    }

    /**
     * 把一档剖面的**视觉状态**一次性写到窗外（必须同帧做完，不能分帧）。
     *
     * 各步顺序有意为之：
     *
     * 1. 星点层 / 深空层开关 —— 只改可见性，最便宜；
     * 2. 深空亮度 —— 会重建 2068 个天体的顶点色（毫秒级）；
     * 3. 底图 —— 母星系全景 / 黑底都是现成的；程序化天图若还没烘好就**保留当前底图**；
     * 4. 团成员星系 —— 首次进虚空要 `createWithMeshModel`（约 0.5 s），
     *    放在最后是为了"即使它失败，前三步也已经生效"，窗外不会是半黑半亮。
     *
     * @param profile 要应用到的剖面
     * @param galaxies 虚空档的团成员星系（其它档传空列表）
     * @param proceduralGalaxyId 程序化档要显示的是哪个星系的天；其它档传 `null`
     */
    private fun applySkyProfileNow(
        profile: SkyProfile,
        galaxies: List<VoidGalaxy>,
        proceduralGalaxyId: String? = null,
    ) {
        val space = space ?: return
        space.setStarCatalogVisible(profile.usesStarCatalog)
        space.setDeepSkyVisible(profile.usesDeepSky)
        space.setDeepSkyBrightness(profile.deepSkyBrightnessScale)
        when {
            profile == SkyProfile.VOID -> {
                space.replaceSkyTexture(sharedVoidSkyTexture())
                space.showVoidGalaxies(galaxies)
            }
            profile == SkyProfile.WARP_SHEAR -> {
                // 疾驰档：纯黑底 + 撤掉团成员星系层。窗外只剩星尘光束、
                // 船尾后掠的星系模型与红移色层（见 `WarpShearVision`）。
                space.replaceSkyTexture(sharedVoidSkyTexture())
                space.clearVoidGalaxies()
                // 程序化天图不再需要：它追不上船的位移，留着只是白占显存
                closeProceduralSkyTexture()
                pendingProceduralGalaxyId = null
            }
            profile.usesProceduralBackdrop -> {
                space.clearVoidGalaxies()
                if (proceduralGalaxyId == null) {
                    // 理论上不会发生（程序化档 = 在某个星系内）；宁可留一张旧天，也不换黑屏
                    pendingProceduralGalaxyId = null
                    Log.w(TAG_EDITOR_HOST, "SKY-PROFILE: 程序化档没有星系 id，保留当前底图")
                } else if (bindProceduralSkyTexture(space, GalaxySkyBakeOrder.entry(proceduralGalaxyId))) {
                    pendingProceduralGalaxyId = null
                } else {
                    // 天图还在后台烘：先保留上一张（母星系档那张），等烘好再走一次闪光换过去。
                    // 绝不先换黑底再等图 —— 那等于让玩家看一眼"天空施工中"。
                    // 但**烘不出来**是另一回事：那时必须改黑底，否则窗外是上一颗星系的天（缺口 #22）。
                    pendingProceduralGalaxyId = proceduralGalaxyId
                    val order = GalaxySkyBakeOrder.entry(proceduralGalaxyId)
                    GalaxySkyTextureCache.request(order)
                    if (proceduralSkyBackdropOf(order.key) == ProceduralSkyFallback.Backdrop.BLACK_SKY) {
                        dropProceduralSkyToBlack(space, proceduralGalaxyId, "天图烘焙失败")
                    }
                }
            }
            else -> {
                // 母星系贴图可能还没到（首次 supplyAssets 之前）：那就留着当前贴图，等它到了再绑。
                // 但**必须验有效**：疾驰档回落这里曾拿到已被关闭的贴图（BUG-0084 第 2 次复现），
                // 平台会拒绝绑定、窗外停在黑底上。
                val candidate = texture
                when {
                    candidate == null -> Unit
                    !candidate.valid -> {
                        Log.w(
                            TAG_EDITOR_HOST,
                            "SKY-PROFILE: 母星系贴图已关闭（identity=${System.identityHashCode(candidate)}），" +
                                "保留当前底图，等 supplyAssets 重给",
                        )
                        texture = null
                    }
                    else -> space.replaceSkyTexture(candidate)
                }
                // 先让材质改指母星系全景，再关程序化天图；顺序反了会有一帧采样到已释放的纹理
                closeProceduralSkyTexture()
                space.clearVoidGalaxies()
                pendingProceduralGalaxyId = null
            }
        }
        Log.i(
            TAG_EDITOR_HOST,
            "SKY-PROFILE: 已应用${profile.label} 全景底=${profile.usesBakedPanorama}" +
                " 星点=${profile.usesStarCatalog} 深空=${profile.usesDeepSky}" +
                " 星系=${galaxies.size} 天图星系=${proceduralGalaxyId ?: "-"}" +
                " 等天图=${pendingProceduralGalaxyId ?: "-"}",
        )
        // TRACE-PROBE(P02) 本帧实际挂上窗外的团成员星系（"渲染了哪些星系"的名单）。
        if (galaxies.isNotEmpty()) {
            FlightTrace.event(TraceChannel.SKY, TraceCounters.SKY_VOID_GALAXIES) {
                "虚空星系层 ${galaxies.size} 个：" +
                    galaxies.take(TRACE_GALAXY_LIST_LIMIT).joinToString("、") { it.label } +
                    if (galaxies.size > TRACE_GALAXY_LIST_LIMIT) {
                        "…（只列前 $TRACE_GALAXY_LIST_LIMIT 个）"
                    } else {
                        ""
                    }
            }
        }
    }

    /**
     * 该订单的天图现在处于哪一阶段（喂给 [ProceduralSkyFallback] 的纯判据）。
     *
     * 判据只看两件事实：缓存里有没有这张图、缓存有没有把它标成失败。
     * "注册两次都失败"由调用方另判（[proceduralSkyRetryKey]），那属于 GPU 侧失败。
     *
     * @param key 订单键
     * @return 阶段（READY / BAKING / FAILED）
     */
    private fun proceduralSkyStatusOf(key: String): ProceduralSkyFallback.BakeStatus =
        when {
            GalaxySkyTextureCache.isReady(key) -> ProceduralSkyFallback.BakeStatus.READY
            GalaxySkyTextureCache.hasFailed(key) -> ProceduralSkyFallback.BakeStatus.FAILED
            else -> ProceduralSkyFallback.BakeStatus.BAKING
        }

    /**
     * 这一帧窗外底图该做什么（[ProceduralSkyFallback.backdropFor] 的组合根封装）。
     *
     * 把"注册两次都失败"也算成 failed：那说明这张天图在本机上**绑不上去**，
     * 与"烘不出来"对玩家的后果相同。
     *
     * @param key 订单键
     * @return 底图做法
     */
    private fun proceduralSkyBackdropOf(key: String): ProceduralSkyFallback.Backdrop {
        val registeredTwice =
            proceduralSkyFailedKey == key && proceduralSkyRetryKey == key
        val status =
            if (registeredTwice) {
                ProceduralSkyFallback.BakeStatus.FAILED
            } else {
                proceduralSkyStatusOf(key)
            }
        return ProceduralSkyFallback.backdropFor(status)
    }

    /**
     * 天图烘不出来 / 绑不上去时**改黑底**（缺口 #22 后半）。
     *
     * 为什么不能保留当前底图：程序化档窗外那张图**就是**上一颗星系的天。
     * 留着它等于告诉玩家"这里就是那儿"，比黑底更糟（黑底是没画出来，假天空是画错了）。
     * 星空层 / 深空层不受影响 —— 它们由剖面单独控制，所以窗外是"无星底 + 星空层"。
     *
     * @param space 当前窗外的宇宙
     * @param galaxyId 本该显示哪颗星系的天
     * @param reason 日志用原因（烘焙失败 / 绑定失败）
     */
    private fun dropProceduralSkyToBlack(
        space: PortholeSpace,
        galaxyId: String,
        reason: String,
    ) {
        // 幂等：失败之后每帧都会走到这里；重绑同一条黑底会每帧刷一条 `PORTHOLE-SPACE` 日志，
        // 而且"已经改过"与"还没改"是同一份状态，不需要重复动 GPU 侧。
        if (droppedProceduralGalaxyId == galaxyId) return
        // 先换黑底再关旧图：顺序反了会有一帧采样到已释放的纹理（同 `applySkyProfileNow`）
        space.replaceSkyTexture(sharedVoidSkyTexture())
        closeProceduralSkyTexture()
        pendingProceduralGalaxyId = null
        // 跟随层的「窗外键」必须跟着变空，否则读数会继续报那张已经不在窗外的天图
        if (skyFollow.galaxyId == galaxyId) skyFollow.onDropped()
        // 同一颗星系只打一行：失败之后每一帧都会走到这里，逐帧打会把日志刷满
        droppedProceduralGalaxyId = galaxyId
        Log.w(
            TAG_EDITOR_HOST,
            "SKY-PROFILE: $reason 星系=$galaxyId → 改黑底（不许把上一星系的天空当新星系）",
        )
    }

    /**
     * 把某个星系的程序化天图绑到窗外；还没烘好 / 注册失败时返回 `false`。
     *
     * ## 为什么由组合根注册
     *
     * 烘焙在后台线程（[GalaxySkyTextureCache]），绑定发生在帧循环 / 闪光回调里：
     * 两边职责不同，本函数只在场景与材质都已就绪时动手。
     *
     * ⚠️ **已知代价**：这里的 `TextureResource.create` 落在主线程。KB **C50** 已实测
     * `create(Bitmap)` **允许后台调用**（api-reference 无 `@MainThread`），单次成本
     * 800–919 ms 且与像素数无关 —— 所以这一段在主线程付了约 0.8 s。
     * 改成后台注册要额外处理"帧循环里同步取值 + 失败重试"的顺序（旧注释写的
     * 「必须在渲染线程」是未核实推断，不要照抄）。见审查 `code-review-2026-11-14-gpu.md` 的余项。
     *
     * ## 换图顺序
     *
     * 先绑新图、再关旧图：材质还指着旧图时 `close()` 会让这一帧采样到已释放的纹理。
     * 母星系贴图**不在这里关** —— 它的所有权在调用方（同一张还给穹顶用）。
     *
     * @param space 当前窗外的宇宙（必须还是本类正在用的那一个）
     * @param order 要显示的那张天图的烘焙订单（键 + 星系 id + 观察者参数）
     * @return true = 窗外已换成该订单的天图
     */
    private fun bindProceduralSkyTexture(space: PortholeSpace, order: GalaxySkyBakeOrder): Boolean {
        val galaxyId = order.galaxyId
        // 允许失败后重试一次（2026-11-03：避免「到站仍是旧天、再加速才换」）
        if (proceduralSkyFailedKey == order.key && proceduralSkyRetryKey == order.key) {
            Log.w(TAG_EDITOR_HOST, "GALAXY-SKY: bind fail（已重试）键=${order.key}")
            return false
        }
        val existing = proceduralSkyTexture
        if (existing != null && proceduralSkyKey == order.key) {
            space.replaceSkyTexture(existing)
            // 复用这条路**也必须**记「窗外这张是哪个桶」。
            // 漏掉这一步时 `SkyFollow.takeApplicableOrder` 下一个陷阱：它只在 `appliedKey`
            // 与订单键不同时才返回订单 —— appliedKey 永远是 null ⇒ 每帧都返回同一张订单，
            // 于是每帧重绑一次贴图并打两条日志（BUG-0179 实测系内巡航 66 条/秒，
            // 顺带把 logcat 环缓冲冲掉，取证时一行航行日志都留不下）。
            if (skyFollow.galaxyId == galaxyId) skyFollow.onBound(order.key)
            Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: bind ok（复用）键=${order.key}")
            return true
        }
        val bitmap = GalaxySkyTextureCache.takeReady(order.key) ?: return false
        if (DEBUG_PROCEDURAL_SKY_DEMO) dumpGalaxySkyBitmap(bitmap, galaxyId)
        val created =
            try {
                TextureResource.create(bitmap)
            } catch (error: Throwable) {
                Log.w(
                    TAG_EDITOR_HOST,
                    "GALAXY-SKY: bind fail 键=${order.key} -> ${error.message}（保留当前底图，可再试一次）",
                )
                null
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        if (created == null) {
            if (proceduralSkyFailedKey == order.key) {
                proceduralSkyRetryKey = order.key
            } else {
                proceduralSkyFailedKey = order.key
                // 清失败标记前允许下一帧再 request：缓存可能仍有位图
                GalaxySkyTextureCache.request(order)
            }
            return false
        }
        space.replaceSkyTexture(created)
        closeProceduralSkyTexture()
        proceduralSkyTexture = created
        proceduralSkyKey = order.key
        proceduralSkyFailedKey = null
        proceduralSkyRetryKey = null
        // 窗外已经换成这张真天图了：清掉"上次改过黑底"的记账，否则同一星系的再次失败会被幂等挡住
        droppedProceduralGalaxyId = null
        // 跟随侧要知道"窗外这张是哪个桶"：换图成功之后才能标已烘
        if (skyFollow.galaxyId == galaxyId) skyFollow.onBound(order.key)
        Log.i(
            TAG_EDITOR_HOST,
            "GALAXY-SKY: bind ok 键=${order.key} 观察者R=${"%.2f".format(order.parameters.observerRadiusKpc)}kpc" +
                " h=${"%.2f".format(order.parameters.observerHeightKpc)}kpc",
        )
        return true
    }

    /**
     * 关掉本类持有的程序化天图（幂等）。
     *
     * 只关 GPU 贴图，不清 [GalaxySkyTextureCache] 的 CPU 缓存：
     * 同一对星系之间来回飞时，重新烘焙一次是秒级浪费。
     */
    private fun closeProceduralSkyTexture() {
        val previous = proceduralSkyTexture ?: return
        proceduralSkyTexture = null
        proceduralSkyKey = null
        runCatching { previous.close() }
            .onFailure { Log.w(TAG_EDITOR_HOST, "GALAXY-SKY: 释放程序化天图失败 -> ${it.message}") }
    }

    /**
     * 把烘焙好的天图导出成 PNG（只在 [DEBUG_PROCEDURAL_SKY_DEMO] 打开时调用）。
     *
     * ## 为什么需要它
     *
     * 空间层截图抓不到窗外画面（KB C20），而"这张天图长什么样"恰恰是阶段 D
     * 唯一无法从日志判断的东西：角距、消光、亮度都能打数字，**有没有一条带**
     * 只能看图。所以在注册 GPU 之前把同一张位图落盘，`adb pull` 出来直接看。
     *
     * 产品构建里调用点被编译期常量关掉，不会产生任何文件。
     *
     * @param bitmap 即将注册的位图（本函数不回收它）
     * @param galaxyId 星系 id（进文件名，便于对照日志）
     */
    private fun dumpGalaxySkyBitmap(bitmap: Bitmap, galaxyId: String) {
        runCatching {
            val directory = File(appContext.getExternalFilesDir(null), "galaxy-sky").apply { mkdirs() }
            val safeName = galaxyId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(directory, "galaxy-sky-$safeName.png")
            FileOutputStream(file).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
            Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: [调试] 天图已导出 ${file.absolutePath}")
        }.onFailure {
            Log.w(TAG_EDITOR_HOST, "GALAXY-SKY: [调试] 天图导出失败 -> ${it.message}")
        }
    }

    /**
     * 跃迁逼近 + 天空交接（每帧一次，P3）。
     *
     * 一条链上四件事，顺序有讲究：
     *
     * 1. **推进逼近时间线**（[WarpApproachRig]）：窗口开着的 10 s 里算出"该画光点 / 光斑 / 模型"，
     *    并把贴脸模型摆到窗外。时钟就是 [WarpTransit.countdownSeconds]。
     * 2. **光斑遮挡**：第 ①② 段用虚空档的加法贴片当"光点 / 光斑"（复用既有网格，零新建件）。
     * 3. **白闪**：第 ⑤⑥ 段把闪光壳的不透明度交给 `approachFlashCover`。
     * 4. **换天**：只在 `skySwapDue`（白闪峰值那一帧）提交程序化天 —— 这是 P3 相对旧实现
     *    唯一变的语义（旧：窗口一开就换；新：贴脸 + 拉线 + 白闪之后才换）。
     *
     * @param session 飞行会话（只读跃迁时钟与目标方向）
     */
    private fun advanceWarpSkyHandoff(session: FlightSession) {
        val landing = session.predictedLanding
        val target = session.warpTarget()
        // 演示模式把"这一趟要去哪个星系"整个接管：真实跃迁状态一概不看，
        // 否则模拟器里（拖不动空间面板、飞不到目标）根本进不了窗口期
        val demoGalaxyId = debugApproachGalaxyId
        val destinationGalaxyId =
            demoGalaxyId ?: landing?.location?.galaxyId ?: target?.let { destinationGalaxyIdOf(it) }
        val destinationDirection =
            if (demoGalaxyId != null) demoApproachDirection(currentViewerPose().eyeM)
            else landing?.centerDirection ?: target?.direction
        val approach = advanceWarpApproach(session, destinationGalaxyId, destinationDirection)
        val decision =
            WarpSkyHandoff.decide(
                currentGalaxyId = session.location.galaxyId,
                // 演示只演"贴近 → 拉线 → 白闪"，**不提交换天**：换天是"真的到了"才该发生的事，
                // 而且演示用的 id 没有对应天图，提交会启动一次 24 s 的 1024² 烘焙并把天球换成别处
                // （2026-11-15 实测：`GALAXY-SKY 耗时=24339ms` 吃掉了演示全程的帧）
                destinationGalaxyId = if (demoGalaxyId != null) null else destinationGalaxyId,
                destinationDirection = destinationDirection,
                homeGalaxyId = HomeGalaxy.ID,
                isInTransit = demoGalaxyId == null && session.warp.isInTransit,
                // 窗口开着**不等于**该收起光点（2026-11-15 修正，BUG-0106）：
                // 时间线现在跑在**表演时钟**上（5–10 s），而退出窗口比表演早开
                // （窗口 = 剩余 10 s）。旧写法在窗口一开就撤掉手递光的远方光点，
                // 而表演还没开始 ⇒ 逼近末段最多有 10 s 窗外**什么都没有**，
                // 玩家看到的就是"前方没有任何星系光点，直接白光一闪"。
                // 正确的交接点是"时间线接管"（`approach != null`），不是"窗口打开"。
                isWithinCaptureWindow =
                    demoGalaxyId == null && session.warp.isWithinCaptureWindow && approach == null,
                skySwapDue = approach?.skySwapDue == true,
                overshot = demoGalaxyId == null && session.warp.overshot,
                matchingSecondsLeft = session.warp.matchingSecondsLeft,
                alreadyAppliedProceduralGalaxyId = appliedProceduralGalaxyId,
            )
        decision.prefetchGalaxyId?.let { GalaxySkyTextureCache.request(it) }

        val impostor = windowImpostorOf(destinationGalaxyId, destinationDirection, approach)
            ?: decision.approachImpostor
        // 角径与亮度是**连续量**（光斑段每帧都变），所以它们绝不能进"重建网格"的判据 ——
        // 旧实现把两者烘进顶点，实测 9.6 次/秒重建一张贴片（BUG-0104）。
        // 现在：网格按"同一颗星系"只建一次，角径走实体缩放、亮度走材质基色。
        if (impostor != null) {
            space?.showVoidGalaxyImpostor(approachVoidGalaxyTintOf(impostor))
            space?.setVoidGalaxyImpostorLook(impostor.halfAngleDegrees, impostor.brightness)
            warpApproachImpostorGalaxyId = impostor.galaxyId
        } else {
            clearWarpApproachImpostorIfNeeded()
        }

        val commitId = decision.commitProceduralGalaxyId ?: return
        if (warpSkyCommitRequestedGalaxyId == commitId) return
        commitDestinationProceduralSkyAtWindow(commitId)
    }

    /**
     * 天球跟随：星系内位移 → 银河带偏航 + 按桶重烘（方案 §3.1 / §3.2）。
     *
     * ## 每帧做四件事
     *
     * 1. **确保已进入**：程序化档里第一次看到"已在目标星系内"就 [SkyFollow.enter]，
     *    把抵达点设为基线并排入进入点的烘焙（与抵达那张同一个键，所以通常直接命中）；
     * 2. **推进一帧**：里程取 `FlightSession.warpTravelledLightYears` 的差分，
     *    航向取锁定目标的方向 —— 这样"这一帧飞了多远"与 3D 位移是同一把尺子；
     * 3. **转天球**：偏航角喂 [PortholeSpace.setGalaxyBandYaw]，零烘焙成本；
     * 4. **换图**：越过 0.30 kpc / 0.40 kpc 阈值的桶烘好之后直接换上。
     *    这里**不走闪光**：同一颗星系里换一片天是"飞到别处"，不是"换了一个世界"，
     *    闪白会把连续飞行打断成一次跳跃。
     *
     * ## 为什么只对程序化档生效
     *
     * 母星系档窗外是离线烘好的全景贴图，换一张要走离线观察者网格（方案 §3.4 / Q1=B）；
     * 在那之前，母星系里飞多远天都不变 —— 已知缺口，不是本函数漏了分支。
     *
     * @param session 飞行会话（只读所在层级、锁定目标与已飞里程）
     */
    private fun advanceSkyFollow(session: FlightSession) {
        if (appliedSkyProfile?.usesProceduralBackdrop != true) {
            leaveSkyFollow()
            return
        }
        val trackedId = appliedProceduralGalaxyId ?: session.location.galaxyId
        if (!session.location.isInsideGalaxy || trackedId == null) {
            leaveSkyFollow()
            return
        }
        if (!skyFollow.isTracking || skyFollow.galaxyId != trackedId) {
            val diskRadiusKpc = GalaxyModelRecipe.of(trackedId).diskRadiusKpc
            val order =
                skyFollow.enter(
                    galaxyId = trackedId,
                    diskRadiusKpc = diskRadiusKpc,
                    frame = GalacticFrame(PROCEDURAL_SKY_POLE_TILT_DEGREES, PROCEDURAL_SKY_POLE_ROLL_DEGREES),
                    travelledLightYears = session.travelledLightYearsTotal,
                )
            GalaxySkyTextureCache.request(order)
            Log.i(
                TAG_EDITOR_HOST,
                "SKY-FOLLOW: 开始跟随 星系=$trackedId 进入点键=${order.key} " +
                    "盘半径=${"%.2f".format(diskRadiusKpc)}kpc 里程起点=" +
                    "%.3f ly".format(session.travelledLightYearsTotal),
            )
        }
        // 位移方向 = **船头在天球里的方向**（不是锁定目标方向）：
        // 前进分量就是沿船头走的；`warpTarget()` 为空（巡航没锁目标）时它也是准的，
        // 而目标方向在自动对准完成前与真实位移差一个夹角 —— 乘上几十 kpc 就是几十 kpc 的误差
        val heading = session.state.value.headingDirection().let {
            DoubleVec3(it.x.toDouble(), it.y.toDouble(), it.z.toDouble())
        }
        lastOdometerLightYears = session.travelledLightYearsTotal
        val tick =
            skyFollow.tick(
                // 传**窗外那颗星系**的 id，而不是 `session.location.galaxyId`：
                // 两者在真实抵达时相同，但演示路径（`sky procedural`）下窗外与飞行位置
                // 不是同一颗星系，按位置判会让 tick 每帧判成"换了星系"→ leave → 永远不跟
                galaxyId = trackedId,
                travelledLightYears = session.travelledLightYearsTotal,
                heading = heading,
            )
        // 与上次相差小于 1e-4 rad 时 `setGalaxyBandYaw` 自己会早退，所以这里不用节流。
        // 轴取银极（不是天球 +Y）：盘面在世界里是斜的，绕 +Y 会把带拧出盘面
        val poleAxis =
            skyFollow.poleAxisSky?.let {
                Vec3(it.x.toFloat(), it.y.toFloat(), it.z.toFloat())
            } ?: Vec3.UP
        space?.setGalaxyBandYaw(tick.bandYawRadians, poleAxis)
        tick.bakeOrder?.let { order ->
            GalaxySkyTextureCache.request(order)
            Log.i(
                TAG_EDITOR_HOST,
                "SKY-FOLLOW: 越过阈值，排入重烘 键=${order.key} " +
                    "半径=${"%.3f".format(order.parameters.observerRadiusKpc)}kpc " +
                    "高度=${"%.3f".format(order.parameters.observerHeightKpc)}kpc " +
                    "方位=${"%.1f".format(Math.toDegrees(tick.bandYawRadians.toDouble()))}°",
            )
        }
        val ready = skyFollow.takeApplicableOrder(GalaxySkyTextureCache::isReady)
        val live = space
        if (ready != null && live != null && bindProceduralSkyTexture(live, ready)) {
            Log.i(TAG_EDITOR_HOST, "SKY-FOLLOW: 已换上跟随天图 键=${ready.key} 状态=${skyFollow.statusText()}")
        }
        // 跟随重烘也可能烘不出来：那份天图代表"我飞到了盘内的另一处"，
        // 留着上一张等于把玩家标在错误的位置上 —— 改黑底（每帧判一次，失败时机不确定）
        val pendingKey = skyFollow.pendingSkyKey
        if (ready == null && live != null && pendingKey != null &&
            proceduralSkyBackdropOf(pendingKey) == ProceduralSkyFallback.Backdrop.BLACK_SKY
        ) {
            dropProceduralSkyToBlack(live, skyFollow.galaxyId ?: trackedId, "跟随天图烘焙失败")
        }
    }

    /** 停止天球跟随并把偏航复位（幂等；不在跟踪时只把偏航写 0）。 */
    private fun leaveSkyFollow() {
        if (skyFollow.isTracking) {
            Log.i(TAG_EDITOR_HOST, "SKY-FOLLOW: 停止跟随（离开星系） 末状态=${skyFollow.statusText()}")
        }
        skyFollow.leave()
        space?.setGalaxyBandYaw(0f)
    }

    /**
     * 跃迁疾驰档（切片 1：R1 熄天球 / R2 直线光束 / R3 船尾星系后掠 / R4 红移色层）。
     *
     * ## 判据
     *
     * [WarpShearVision.isActive]：在 `TRANSIT`、逼近相位不是 `PERFORMANCE`、
     * 且 `tier ≥ JUMP_SECTOR`。
     *
     * `APPROACH` **不算退出**：逼近前 90% 窗外只有目标一个光点，那一段仍然是疾驰；
     * 一到 `PERFORMANCE`（贴脸 / 模型显现 / 白闪 / 换天）就必须退出，那一段要天球与天体层。
     * 详见 [WarpShearVision] 的文档注释（首版按"逼近就退出"写，结果一次都没进过档）。
     *
     * ## 为什么"进出"与"每帧"分开做
     *
     * 只有**跨过判据**那一帧才换剖面（`applySkyProfileOf` 内部还会判重，这里提前挡一次
     * 是为了让日志只有一行、且不进白闪路径）；遮罩每帧更新**朝向**、按
     * [WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS] 重建**几何**（档位会继续升，
     * 破碎 / 泼洒 / 波速都要跟着变）。
     *
     * ## 退出时给什么（BUG-0105 修复）
     *
     * 遮罩按 [WarpRedshiftCurtain.FADE_SECONDS] 淡出，**不是**一帧归零 ——
     * 降档就是减速，红移该随速度退。剖面仍然立刻按**层级**重选（`skyProfileOf`）：
     * 熄天球 / 装天球是"换一层表现"，与颜色衰减是两件事。
     *
     * @param session 飞行会话（只读档位 / 跃迁相位 / 逼近相位 / 所在星系）
     * @param deltaSeconds 本帧秒数（淡入淡出与波浪相位用）
     */
    private fun advanceWarpShear(session: FlightSession, deltaSeconds: Float) {
        val active =
            WarpShearVision.isActive(
                tier = session.tier(),
                inTransit = session.warp.isInTransit,
                approachPhase = session.approachPhase,
            )
        val stepSeconds = if (deltaSeconds.isFinite() && deltaSeconds > 0f) deltaSeconds else 0f
        shearCurtainFade =
            WarpRedshiftCurtain.fadeStep(
                current = shearCurtainFade,
                target = if (active) 1f else 0f,
                deltaSeconds = stepSeconds,
            )
        advanceShearCurtainTuning(session, stepSeconds)
        if (active) {
            // 相位按**当帧波速**累加（不是按秒乘波速）：波速在 2 s 内渐变时相位必须连续。
            shearCurtainPhaseRadians += stepSeconds * currentShearCurtainTuning.waveSpeedRadPerSecond
        }
        advanceRedshiftCurtain(session, stepSeconds)
        if (active == warpShearActive) return
        warpShearActive = active
        if (active) {
            startShearDeparture(session)
        } else {
            shearDepartureGalaxyId = null
        }
        val tier = session.tier()
        val tuning = currentShearCurtainTuning
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-SHEAR: ${if (active) "进入" else "退出"} 档位=${tier.titleZh}" +
                " 蓝移=#%06X".format(tuning.frontRgb) +
                " 红移=#%06X".format(tuning.rearRgb) +
                " 边缘=%.1f°".format(tuning.rimAngleDeg) +
                " 破碎=%.2f".format(tuning.edgeBreakup) +
                " 波速=%.2f rad/s".format(tuning.waveSpeedRadPerSecond) +
                " 边缘波形=不规则×%d".format(WarpRedshiftCurtain.EDGE_WAVE_COMPONENT_COUNT) +
                " 中心上限=%.2f".format(WarpRedshiftCurtain.CENTER_BRIGHTNESS_CEILING) +
                " 亮度=%.2f".format(tuning.peakStrength) +
                " 光束最长=${"%.1f".format(StarDustLengthTable.shearMaxLengthMeters(tier))} m" +
                " 梭=%.2f m/%.2f".format(WarpLens.radiusM(tier), WarpLens.ratio(tier)) +
                " 星系=${session.location.galaxyId ?: "-"}",
        )
        applySkyProfileOf(
            session = session,
            reason = if (active) "进入疾驰档" else "退出疾驰档",
            flashSwap = false,
        )
    }

    /**
     * 每帧推进红移 / 蓝移遮罩：朝向每帧写，几何按 [WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS] 重建。
     *
     * ## 朝向取哪一根轴
     *
     * 取**星尘透镜**的船头方向（`StarDustRig.lensForwardStage()`）而不是头姿正前方：
     * 遮罩要贴着同一颗梭形，两者只要用不同来源，转弯时就会看到"水幕歪了、星线没歪"。
     * 透镜还没建起来（速度退化）时退回 `dustNoseStageDirection`，再退化就保持上一帧朝向。
     *
     * ## 淡出期间为什么还要重建
     *
     * 亮度烘在顶点色里，不重建就没有淡出 —— 那正是 BUG-0105 的形态。
     */
    private fun advanceRedshiftCurtain(session: FlightSession, deltaSeconds: Float) {
        val live = space ?: return
        if (shearCurtainFade <= 0f) {
            if (shearCurtainBuilt) {
                live.hideRedshiftCurtain()
                shearCurtainBuilt = false
            }
            shearCurtainSinceRebuild = 0f
            return
        }
        val forward =
            starDustRig?.lensForwardStage()?.takeIf { it.lengthSquared() > MINIMUM_FORWARD_LENGTH_SQUARED }
                ?: dustNoseStageDirection?.takeIf { it.lengthSquared() > MINIMUM_FORWARD_LENGTH_SQUARED }
                ?: return
        // 调试翻转：整体掉头 180°，让固定的舷窗看见"船尾那片红幕"（`shear curtain flip`）。
        // 几何本身左右对称，只改朝向就够，不必重建网格。
        val aim = if (shearCurtainFlipped) -forward else forward
        shearCurtainSinceRebuild += deltaSeconds
        val due =
            !shearCurtainBuilt ||
                shearCurtainSinceRebuild >= WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS
        if (!due) {
            live.orientRedshiftCurtain(aim)
            return
        }
        val geometry =
            WarpRedshiftCurtain.build(
                tuning = currentShearCurtainTuning,
                phaseRadians = shearCurtainPhaseRadians,
                fade = shearCurtainFade,
            )
        live.showRedshiftCurtain(geometry, aim)
        shearCurtainBuilt = true
        shearCurtainSinceRebuild = 0f
    }

    /**
     * 每帧把遮罩外观往目标档位推进一步（**只在这里推**，一帧只推一次）。
     *
     * ## 为什么必须"推"而不是"取"
     *
     * 需求（2026-11-16）：换档后颜色与边缘拉伸要在 2 秒内渐变，不许突变。档位本身是
     * 离散的，所以把"当前长什么样"存成 [shearCurtainTuning]，每帧只走满量程的 `dt/2`：
     * 任意两档**至多** 2 秒到位，而单帧位移足够小（色相每帧约 2 级），看起来是过渡。
     *
     * ## 为什么连梭半径一起推
     *
     * 遮罩顶点是解梭形方程得到的，而梭子随档位变细（`R: 6.6 m → 1.44 m`）。
     * 半径不插值的话，"边缘极角在渐变、椭球却在跳"会让水幕在换档瞬间穿过梭壁。
     *
     * ## 为什么只推一次
     *
     * 相位累加与几何重建都要读它。如果两个调用点各推一次，速率就变成 4 秒满量程的两倍。
     *
     * @param session 飞行会话（只读档位）
     * @param deltaSeconds 本帧秒数
     */
    private fun advanceShearCurtainTuning(session: FlightSession, deltaSeconds: Float) {
        val target = WarpRedshiftCurtain.tuningOf(shearCurtainTierOverride ?: session.tier())
        val previous = shearCurtainTuning
        // 第一帧没有"上一帧"：直接落到目标，避免从零起步拉出一段无意义的过渡。
        shearCurtainTuning =
            if (previous == null) target else WarpRedshiftCurtain.approachTuning(previous, target, deltaSeconds)
    }

    /**
     * 疾驰档的"船尾星系后掠"（R3）：复用 [GalaxyDepartureRig]，方向取**船尾**、时钟 ×5。
     *
     * ## 为什么不等真的飞出盘外
     *
     * 疾驰档的速度下，飞出盘面是几秒到几十秒的事；玩家需要的是"我刚把整颗星系甩在身后"
     * 这个**即时反馈**，所以升档那一帧就起播。真实离别（盘外边界）仍走原路径，
     * 两者共用一件 rig，靠 [shearDepartureGalaxyId] 区分方向与倍率。
     *
     * ## 模型没烘好怎么办
     *
     * 32² 底盘 + 6 k 星点在模拟器上 1.3 s（KB C67），而需求要 ≈1 s 的后掠 ——
     * 实际是"1.3 s 建件 + 1 s 后掠"。这是当前唯一能接受的取舍：宁晚 1 s，
     * 也不能让一颗星系在飞船飞远之后才蹦出来（`GalaxyDepartureRig` 的 3 s 兜底会放弃）。
     *
     * @param session 飞行会话（只读所在星系）
     */
    private fun startShearDeparture(session: FlightSession) {
        val galaxyId = session.location.galaxyId ?: return
        val host = content ?: return
        val rig =
            galaxyDepartureRig
                ?: GalaxyDepartureRig(content = host, universeWorld = { space?.universeWorldRoot }, useShaderDisk = galaxyDiskUsesShader)
                    .also { galaxyDepartureRig = it }
        if (rig.isRunning) return
        rig.start(galaxyId)
        shearDepartureGalaxyId = galaxyId
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-SHEAR: 船尾星系后掠开始 星系=$galaxyId " +
                "倍率=×${"%.0f".format(WarpShearVision.DEPARTURE_TIME_SCALE)}",
        )
    }

    /**
     * 推进逼近的 3D 模型与外层视觉（P3）。
     *
     * ## 时钟从哪来
     *
     * 就是那 10 s 退出窗口（[WarpTransit.countdownSeconds]）。窗口没开时给 `null`，
     * 时间线按 [WarpApproachTimeline.NO_CLOCK]（= 10 s）处理 —— 也就是"光点段"，
     * 此时窗外的远方星系仍由 [WarpSkyHandoff] 的 impostor 承担。
     *
     * ## 为什么模型要"越早开始烘越好"
     *
     * 32² 底盘在模拟器上要 1.3 s（KB C67）。窗口一开（剩余 10 s）就请求烘焙，
     * 到第 ③ 段（剩余 3 s）时大概率已经好了；没好就走时间线的降级分支（光斑贴脸）。
     *
     * @param session 飞行会话（只读跃迁时钟与船头）
     * @param destinationGalaxyId 目标星系 id；`null` = 这一趟没有星系可贴脸
     * @param destinationDirection 目标方向（**天球**）；这里必须经
     *   [WarpModelPlacement.approachStageDirection] 乘 `R` 才能写进 Stage
     * @return 本帧的视觉参数；不在逼近窗口内（且没有可贴脸的目标）时返回 `null`
     */
    private fun advanceWarpApproach(
        session: FlightSession,
        destinationGalaxyId: String?,
        destinationDirection: Vec3?,
    ): WarpApproachVisual? {
        val demo = debugApproachGalaxyId != null
        // 时钟与总时长必须成对取自同一个来源：取表演段剩余 + 表演段预算（5–10 s 可变）。
        // 以前这里只有固定 10 s 的退出窗口，预算缩到 5 s 时会出现"表演放完了、
        // 时间线还在第 ③ 段"—— 白闪与换天落在表演之后，看着就是"贴脸没放完就闪"。
        val secondsLeft =
            if (demo) debugApproachSecondsLeft() else session.approachPerformanceSecondsLeft()
        val durationSeconds =
            if (demo) WarpApproachTimeline.WINDOW_SECONDS else session.approachPerformanceSeconds()
                ?: WarpApproachTimeline.WINDOW_SECONDS
        val galaxyId = if (demo) debugApproachGalaxyId else destinationGalaxyId ?: session.warpTarget()?.id
        if (secondsLeft == null || galaxyId == null || (!demo && session.warp.overshot)) {
            // 窗口关了 / 没有目标：模型必须立刻隐藏并清掉白闪，否则会留在窗外过曝
            approachFlashCover = 0f
            warpApproachRig?.let { it.clearVisible() }
            pushSkyCoverOpacity()
            return null
        }
        val content = this.content ?: return null
        val rig =
            warpApproachRig
                ?: WarpApproachRig(content, universeWorld = { space?.universeWorldRoot }, useShaderDisk = galaxyDiskUsesShader).also {
                    warpApproachRig = it
                }
        rig.prepare(galaxyId)

        val viewer = currentViewerPose()
        // 模型沿**目标方向**摆（不是沿头姿）：玩家侧头看窗时，星系仍在船的航向上
        // （`spatial-app-dev` 技能：位置只由天球方向 + 船姿态决定，不跟着摄像机跑）。
        //
        // 目标方向是**天球**坐标，必须乘 `R`（天球 → Stage）后才能写进 Transform：
        // 漏这一步时模型按"天球 = Stage"摆，玩家在跃迁中一转船头它就跑到窗户之外、
        // 甚至跑到身后，看起来是"星系从后方飞过去、越飞越小"（BUG-0113）。
        // 演示模式的方向本来就是 Stage（眼睛 → 窗心），不能再乘一次 `R`。
        val direction =
            if (demo) {
                demoApproachDirection(viewer.eyeM)
            } else {
                destinationDirection?.let { skyDirection ->
                    WarpModelPlacement.approachStageDirection(
                        skyDirection = skyDirection,
                        skyToStage = session.state.value.skyRotation,
                    )
                }
            }
        val haloHalfAngleDeg =
            if (demo) {
                WarpApproachTimeline.GLARE_START_HALF_ANGLE_DEG
            } else {
                // 窗口刚开时仍用"远方 impostor"的角径接上，避免光点突然跳一下
                WarpSkyHandoff.approachHalfAngleDegrees(
                    WarpSkyHandoff.approachProgress(session.warp.matchingSecondsLeft),
                )
            }
        logApproachStageTableIfChanged(galaxyId, endsWithSkySwap = destinationGalaxyId != null)
        val visual =
            rig.advance(
                secondsLeft = secondsLeft,
                haloHalfAngleDeg = haloHalfAngleDeg,
                eyeM = viewer.eyeM.toVector3(),
                gazeForwardM = (direction ?: viewer.forward).toVector3(),
                durationSeconds = durationSeconds,
                // 段表按"本段会不会换天"分两套（BUG-0159）。`destinationGalaxyId` 只有落到
                // **星系内**才非空（`destinationGalaxyIdOf` 对团 / 行星系以外的层级返回 null），
                // 而换天恰恰只在它为非空时提交（`WarpSkyHandoff.decide` 的 `needsProcedural`）。
                // 所以它就是"本段会不会换天"的现成判据 —— 为 null 时不能播为换天铺路的收尾。
                endsWithSkySwap = destinationGalaxyId != null,
            )
        approachFlashCover = visual.flashCover * debugApproachFlashFade()
        pushSkyCoverOpacity()
        // 演示走完就自动收尾：不手动停，模型会留在窗外而且时钟会跑成负数。
        // 白闪峰值要**多留一会儿**再淡出：真实路径此刻换天，硬切被换天掩盖了；
        // 演示不换天，不留这两段就根本看不到"闪白"（1 fps 下只有一帧机会）
        if (demo && debugApproachElapsedSeconds() >= demoApproachEndSeconds()) {
            Log.i(TAG_EDITOR_HOST, "WARP-APPROACH: 演示走完（星系=$galaxyId），收尾")
            stopDebugApproach()
        }
        return visual
    }

    /**
     * 段表换了就留一行日志：`WARP-APPROACH: 段表=含换天 / 过站（本段不换天） 目标=…`。
     *
     * ## 为什么要单独一条
     *
     * 修复前两段抵达演出长得一样（[BUG-0159](../../../docs/bugs/BUG-0159-warp-two-leg-approach-duplicated.md)），
     * 事后只能靠"数 `段=` 序列里有没有 `拉线闪白`"来反推是哪一套。写一行显式读数之后，
     * 复测时一眼就能看出"这一段本来就该没有白闪"。
     *
     * @param galaxyId 本段的目标 id（团航点给的是团 id，不是星系 id）
     * @param endsWithSkySwap 本段到站时是否会换天
     */
    private fun logApproachStageTableIfChanged(galaxyId: String, endsWithSkySwap: Boolean) {
        if (approachStageTableLoggedGalaxyId == galaxyId &&
            approachStageTableLoggedSkySwap == endsWithSkySwap
        ) {
            return
        }
        approachStageTableLoggedGalaxyId = galaxyId
        approachStageTableLoggedSkySwap = endsWithSkySwap
        val table = if (endsWithSkySwap) "含换天（贴脸→拉线→白闪→换天）" else "过站（显形后不贴脸、不白闪）"
        Log.i(TAG_EDITOR_HOST, "WARP-APPROACH: 段表=$table 目标=$galaxyId")
        // TRACE-PROBE(P04) 星系逼近模型登台：记录"这一趟渲染了哪些星系"。
        FlightTrace.event(TraceChannel.GALAXY, TraceCounters.GALAXY_APPROACH) {
            "星系逼近登台 目标=$galaxyId 段表=" +
                if (endsWithSkySwap) "含换天" else "过站"
        }
    }

    /**
     * 演示模式的逼近时钟（剩余秒）；已经过点则返回 `0.0`。
     *
     * 用**墙钟**而不是帧累加：模拟器头姿静止时 Stage 帧循环只有约 1 Hz（KB C31），
     * 累加会把"10 秒的窗口"拉成"10 帧的窗口"，六段边界全挤在一起，截图必然错过。
     */
    private fun debugApproachSecondsLeft(): Double =
        (WarpApproachTimeline.WINDOW_SECONDS - debugApproachElapsedSeconds()).coerceAtLeast(0.0)

    /** 演示已走过的**演示时间**（秒，已乘倍率）；`1×` 下与真实秒相同。 */
    private fun debugApproachElapsedSeconds(): Double =
        (System.nanoTime() - debugApproachStartedNanos) / 1_000_000_000.0 * debugApproachSpeed

    /**
     * 演示时模型该沿哪个方向摆：**眼睛 → 最大那扇窗的窗心**。
     *
     * 为什么不能用头姿正前方：舷窗是 Portal，窗外世界只有**透过窗面**才看得见。
     * 2026-11-15 实测：按头姿方向摆（头略有上仰、窗在右前方）时，模型落在窗外世界
     * 的 60° 之外，任何一扇窗都框不到它 —— 日志说"已挂进宇宙世界"，画面却什么都没有。
     *
     * @param eyeM 眼睛位置（Stage 坐标，米）
     * @return 单位方向；没有窗时退回 Stage 正前方
     */
    private fun demoApproachDirection(eyeM: Vec3): Vec3 = windowFacingDirection(eyeM)

    /**
     * "眼睛 → 最大那扇窗的窗心"的单位方向（没有窗时退回 Stage 正前方）。
     *
     * 两处用它：逼近演示的摆位方向、离别的摆位方向。它们都是"把一颗星系摆进玩家
     * 唯一能看见的那块视野里"，而舷窗是 Portal —— 窗外世界只有**透过窗面**才看得见。
     * 2026-11-15 实测：按头姿方向摆（头略有上仰、窗在右前方）时，模型落在窗外世界
     * 的 60° 之外，任何一扇窗都框不到它（日志说"已挂进宇宙世界"，画面却什么都没有）。
     *
     * @param eyeM 眼睛位置（Stage 坐标，米）
     * @return 单位方向；没有窗或退化时退回 Stage 正前方
     */
    private fun windowFacingDirection(eyeM: Vec3): Vec3 {
        val viewport = largestPortholeViewport()?.second ?: return Vec3.FORWARD
        val delta =
            Vec3(
                (viewport.centerM.x - eyeM.x).toFloat(),
                (viewport.centerM.y - eyeM.y).toFloat(),
                (viewport.centerM.z - eyeM.z).toFloat(),
            )
        return if (delta.lengthSquared() < MINIMUM_DIRECTION_LENGTH_SQUARED) Vec3.FORWARD
        else delta.normalized()
    }

    /**
     * 星系离别（需求 1b）：判"刚飞出某个星系"并按帧推进那一颗模型的退远 / 缩小。
     *
     * ## 判据
     *
     * `WarpLocation.galaxyId` 从**非空变 `null`** —— 空中退出（截断层级）或落到团内虚空
     * 都会走这条。`A → B`（直接跃到另一个星系）**不算离别**：那时窗外由逼近表演接手，
     * 再叠一颗"正在离开的 A"就是两颗星系同框。
     *
     * ## 为什么模型可以摆进正前方的窗
     *
     * 物理上飞船离开星系时那颗星系在**身后**，而舷窗只有一个朝向，
     * 不可能同时"背对星系"和"看见星系退远"。所以这是一次**安排过的镜头**：
     * 把刚离开的星系摆到玩家看得见的那扇窗外，让"远离 → 缩小 → 消失"真的能被看到。
     * 方位只在开始那一帧定（[GalaxyDepartureRig] 内部固定），玩家转头时它留在天上。
     *
     * ## 与换天的先后
     *
     * `handleWarpExit` 已经在同一帧把窗外切成虚空档（0.3 s 闪光盖住），
     * 本函数排在它之后 —— 于是模型一出现就是站在黑底上，不会被内部天图叠一层。
     *
     * @param session 飞行会话（只读所在层级）
     * @param deltaSeconds 本帧秒数（演示倍率在外层乘好）
     */
    /**
     * 「盘外边界」：飞出星系盘面后把层级从「星系内」退回「团内虚空」。
     *
     * ## 它补的是需求 1b 的产品触发条件
     *
     * 离别动画的判据是 `location.galaxyId` 从非空变 `null`，而正常玩法里原本没有
     * 让这件事发生的动作（星系内只能锁行星系，档位停在 `JUMP_SYSTEM`）。这条路径把
     * "一直往外飞、飞出盘面"变成那个动作：`GalacticOdometry.hasLeftDisk()` 判到就越界，
     * 由 `FlightSession.crossGalaxyBoundary()` 清层级，下一行 `advanceGalaxyDeparture`
     * 立刻看到 `非空 → null` 并启动退远动画。
     *
     * ## 为什么单独一个积分器
     *
     * 天球跟随只在**程序化档**（别的星系）跑，母星系档窗外是离线全景、没有跟随；
     * 但"离开星系"对每颗星系都要判。所以这里另起一个 `GalacticOdometry` 实例，
     * 数学与基线都相同（进入点 8.15 kpc、累计里程、船头方向），只是不烘天图。
     *
     * ## 跃迁途中不算
     *
     * 跃迁是"跳过一段路"，一次长距离跃迁不该把飞船算到盘外。只有不在 `TRANSIT` 里
     * 累加里程，才符合"一直往外飞"的语义。跃迁抵达另一颗星系时 `galaxyId` 变了，
     * 跟踪会自动重新 `enter`。
     *
     * @param session 飞行会话（只读层级 / 里程 / 船头；越界时调用它的清层级入口）
     */
    private fun advanceGalaxyBoundary(session: FlightSession) {
        val galaxyId = session.location.galaxyId
        if (galaxyId == null) {
            galaxyBoundaryOdometry.leave()
            lastBoundaryOdometerLightYears = session.travelledLightYearsTotal
            return
        }
        if (!galaxyBoundaryOdometry.isTracking || galaxyBoundaryOdometry.galaxyId != galaxyId) {
            val diskRadiusKpc = GalaxyModelRecipe.of(galaxyId).diskRadiusKpc
            galaxyBoundaryOdometry.enter(
                observer =
                    GalacticObserver(
                        galaxyId = galaxyId,
                        radiusKpc = SkyFollow.ENTRY_OBSERVER_RADIUS_KPC,
                        heightKpc = 0.0,
                        azimuthDegrees = 0.0,
                    ),
                diskRadiusKpc = diskRadiusKpc,
                frame = GalacticFrame(PROCEDURAL_SKY_POLE_TILT_DEGREES, PROCEDURAL_SKY_POLE_ROLL_DEGREES),
            )
            lastBoundaryOdometerLightYears = session.travelledLightYearsTotal
            Log.i(
                TAG_EDITOR_HOST,
                "GALAXY-BOUNDARY: 开始跟踪 星系=$galaxyId 盘半径=${"%.2f".format(diskRadiusKpc)} kpc " +
                    "边界=${"%.2f".format(galaxyBoundaryOdometry.boundaryRadiusKpc)} kpc",
            )
            return
        }
        val travelled = session.travelledLightYearsTotal
        val step = travelled - lastBoundaryOdometerLightYears
        lastBoundaryOdometerLightYears = travelled
        if (!(step > 0.0) || session.warp.isInTransit) return
        val heading = session.state.value.headingDirection()
        galaxyBoundaryOdometry.advance(
            deltaLightYears = step,
            skyDirection = DoubleVec3(heading.x.toDouble(), heading.y.toDouble(), heading.z.toDouble()),
        )
        if (!galaxyBoundaryOdometry.hasLeftDisk()) return
        val radiusKpc = galaxyBoundaryOdometry.rawRadiusKpc
        val boundaryKpc = galaxyBoundaryOdometry.boundaryRadiusKpc
        if (!session.crossGalaxyBoundary()) {
            galaxyBoundaryOdometry.leave()
            return
        }
        galaxyBoundaryOdometry.leave()
        Log.i(
            TAG_EDITOR_HOST,
            "GALAXY-BOUNDARY: 飞出盘外 星系=$galaxyId 半径=${"%.2f".format(radiusKpc)} kpc > " +
                "边界=${"%.2f".format(boundaryKpc)} kpc → 层级=${session.location.describe()}",
        )
        // 天图必须当场换到虚空档：`applySkyProfileOf` 原本只挂在 `handleWarpExit` 上
        // （那里没有抵达 / 退出记录就直接返回），而盘外越界**没有记录入队**。
        // 漏掉这一句的症状：离别动画在退远，窗外却还是整张母星系全景。
        applySkyProfileOf(session, "盘外边界")
    }

    /**
     * 星系离别：层级从"某星系内"掉到"虚空"时启动退远动画（需求 1b）。
     *
     * @param session 飞行会话（只读所在层级）
     * @param deltaSeconds 本帧秒数（演示倍率在外层乘好）
     */
    private fun advanceGalaxyDeparture(session: FlightSession, deltaSeconds: Float) {
        val current = session.location.galaxyId
        val previous = lastSeenGalaxyId
        if (current != previous) {
            lastSeenGalaxyId = current
            if (previous != null && current == null) {
                val universeRoot = { space?.universeWorldRoot }
                val rig =
                    galaxyDepartureRig
                        ?: GalaxyDepartureRig(content = content ?: return, universeWorld = universeRoot, useShaderDisk = galaxyDiskUsesShader)
                            .also { galaxyDepartureRig = it }
                rig.start(previous)
            }
        }
        val rig = galaxyDepartureRig ?: return
        if (!rig.isRunning) return
        val viewer = currentViewerPose()
        // 疾驰档（R3）：方向取**船尾**、时钟 ×5 —— 与真实离别的"摆到看得见的窗外"相反，
        // 这一段要表达的是"我把整颗星系甩在身后"，所以它必须真的在身后。
        // 船尾必须**现算**（姿态 → 机头反向）：旧代码读 `dustNoseStageDirection`，
        // 那是星尘层的取证字段，只在星尘层建好且本帧有 delta 时刷新，为空时还会
        // 静默退回"最大那扇窗" —— 于是"甩在身后"的星系偶尔被摆到了正前方。
        val shear = shearDepartureGalaxyId != null
        val speed =
            when {
                shear -> WarpShearVision.DEPARTURE_TIME_SCALE
                departureDemoGalaxyId != null -> departureDemoSpeed.toFloat()
                else -> 1f
            }
        val direction =
            if (shear) {
                WarpModelPlacement.shearRearStageDirection(session.state.value.modelAttitude)
            } else {
                windowFacingDirection(viewer.eyeM)
            }
        val visual =
            rig.advance(
                deltaSeconds = if (deltaSeconds > 0f) deltaSeconds * speed else deltaSeconds,
                eyeM = viewer.eyeM.toVector3(),
                directionM = direction.toVector3(),
            )
        if (visual != null && visual.finished) {
            if (shear) {
                Log.i(TAG_EDITOR_HOST, "WARP-SHEAR: 船尾星系后掠结束 星系=$shearDepartureGalaxyId")
                shearDepartureGalaxyId = null
            } else if (departureDemoGalaxyId != null) {
                stopGalaxyDepartureDemo()
            }
        }
    }

    /**
     * 开始一段**演示**的星系离别（`galaxy leave` 指令）。
     *
     * 为什么需要它：真实离别要求"先把船开进星系内部、再跃迁出去"，而模拟器的空间面板
     * 拖不动（KB C13）—— 5 s 的表演与"模型到底退到多远"就没法分开验。
     * 演示驱动的是**同一套** [GalaxyDepartureTimeline] + [GalaxyDepartureRig]，
     * 差别只在时钟倍率与"不真的改层级"。
     *
     * 但它会**真的把窗外切成虚空档**：离别的画面就是"黑底上一颗退远的星系"，
     * 留着内部天图就没法验画面（与 `sky void` 演示同一个取舍：伪造窗外，不伪造我在哪）。
     *
     * @param galaxyId 要离别的那颗星系；`null` = 当前所在星系，再没有就用占位 id
     * @param speed 表演时钟倍率：`1.0` = 真实 5 s，`0.5` = 放慢一倍便于逐帧截图
     * @param holdSeconds 把表演时钟钉在某一秒（取证用）；`null` = 正常推进
     * @return 一行中文回执
     */
    private fun galaxyDepartureLine(galaxyId: String?, speed: Double, holdSeconds: Double? = null): String {
        val space = space ?: return "GALAXY-DEPARTURE: 舞台还没就绪（先 `stage open` 或按界面上的沉浸按钮）"
        val resolved =
            galaxyId
                ?: flight?.location?.galaxyId
                ?: "galaxy:departure-demo"
        departureDemoGalaxyId = resolved
        departureDemoSpeed = speed.coerceIn(0.1, 4.0)
        galaxyDepartureRig?.close()
        val rig =
            GalaxyDepartureRig(content = content ?: return "GALAXY-DEPARTURE: 内容容器还没建好", universeWorld = { space.universeWorldRoot }, useShaderDisk = galaxyDiskUsesShader)
        galaxyDepartureRig = rig
        // 演示不真的改层级，但要把窗外切到虚空档 —— 不然模型会叠在内部天图上
        appliedSkyProfile = SkyProfile.VOID
        appliedProceduralGalaxyId = null
        val location = flight?.location
        val galaxies = if (location == null) emptyList() else voidGalaxiesOf(location)
        applySkyProfileNow(SkyProfile.VOID, galaxies)
        rig.holdAt(holdSeconds)
        rig.start(resolved)
        Log.i(
            TAG_EDITOR_HOST,
            "GALAXY-DEPARTURE: [演示] 开始 星系=$resolved 倍率=${"%.2f".format(departureDemoSpeed)}" +
                " 时长=${"%.1f".format(GalaxyDepartureTimeline.DEPARTURE_SECONDS / departureDemoSpeed)} s" +
                "（起点 ${"%.1f".format(GalaxyDepartureTimeline.START_DISTANCE_M)} m → " +
                "终点 ${"%.0f".format(GalaxyDepartureTimeline.END_DISTANCE_M)} m，缩到 " +
                "${GalaxyDepartureTimeline.PIXEL_ANGULAR_DIAMETER_DEGREES}°/px 即隐藏）",
        )
        return "GALAXY-DEPARTURE: 离别演示开始 星系=$resolved 倍率=${"%.2f".format(Locale.US, departureDemoSpeed)} " +
            "时长=${"%.1f".format(Locale.US, GalaxyDepartureTimeline.DEPARTURE_SECONDS / departureDemoSpeed)} s" +
            "（${"%.1f".format(Locale.US, GalaxyDepartureTimeline.START_DISTANCE_M)} m " +
            "${"%.1f".format(Locale.US, GalaxyDepartureTimeline.angularDiameterDeg(GalaxyDepartureTimeline.START_DISTANCE_M))}°" +
            " → ${"%.0f".format(Locale.US, GalaxyDepartureTimeline.END_DISTANCE_M)} m <1 px 后隐藏）"
    }

    /** 结束离别演示并收掉模型（幂等）。 */
    private fun stopGalaxyDepartureDemo() {
        if (departureDemoGalaxyId == null) return
        departureDemoGalaxyId = null
        galaxyDepartureRig?.stop()
        Log.i(TAG_EDITOR_HOST, "GALAXY-DEPARTURE: [演示] 已收尾")
    }

    /** 白闪峰值停留的演示时间（秒）；`0.35` ≈ 真实路径里"换天那一瞬"的观感时长。 */    private fun demoApproachEndSeconds(): Double =
        WarpApproachTimeline.WINDOW_SECONDS + DEMO_FLASH_HOLD_SECONDS + DEMO_FLASH_FADE_SECONDS

    /**
     * 演示收尾时白闪的淡出系数（1 = 不淡、0 = 已淡完）。
     *
     * 只在演示里用：真实路径的"闪白 → 换天"是硬切（换天把硬切盖住了），
     * 而演示不换天，硬切就是"白屏一秒后突然回到舱内"，看起来像崩了。
     */
    private fun debugApproachFlashFade(): Float {
        if (debugApproachGalaxyId == null) return 1f
        val fadeStart = WarpApproachTimeline.WINDOW_SECONDS + DEMO_FLASH_HOLD_SECONDS
        val elapsed = debugApproachElapsedSeconds()
        return when {
            elapsed <= fadeStart -> 1f
            elapsed >= fadeStart + DEMO_FLASH_FADE_SECONDS -> 0f
            else -> (1.0 - (elapsed - fadeStart) / DEMO_FLASH_FADE_SECONDS).toFloat()
        }
    }

    /**
     * 开始一次**演示**的逼近（`galaxy approach` 指令）。
     *
     * 为什么需要它：真实逼近要"船头转进 2° 锥 → 0.6 s 对齐 → 3 s 充能 → 逐档跃迁 → 10 s 窗口"，
     * 而模拟器的空间面板拖不动（KB C13）—— 六段的边界与"模型到底画没画出来"就没法分开验。
     * 演示只驱动**同一套** `WarpApproachTimeline` + `WarpApproachRig`，差别只在时钟来源。
     *
     * @param galaxyId 要贴脸的星系 id；`null` = 借当前锁定目标的星系（都没有就用占位 id）
     * @param speed 时钟倍率（`1` = 真实 10 s；`0.5` = 放慢一倍，方便截图对段）
     */
    private fun startDebugApproach(galaxyId: String?, speed: Double) {
        val resolved =
            galaxyId
                ?: flight?.warpTarget()?.let { destinationGalaxyIdOf(it) }
                ?: "galaxy:approach-demo"
        debugApproachGalaxyId = resolved
        debugApproachSpeed = speed.coerceIn(0.1, 4.0)
        debugApproachStartedNanos = System.nanoTime()
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-APPROACH: 演示开始 星系=$resolved 倍率=${"%.2f".format(debugApproachSpeed)} " +
                "（${"%.1f".format(WarpApproachTimeline.WINDOW_SECONDS / debugApproachSpeed)} s 走完六段）",
        )
    }

    /** 结束演示并收掉模型 / 白闪（幂等）。 */
    private fun stopDebugApproach() {
        if (debugApproachGalaxyId == null) return
        debugApproachGalaxyId = null
        debugApproachStartedNanos = 0L
        approachFlashCover = 0f
        warpApproachRig?.clearVisible()
        pushSkyCoverOpacity()
    }

    /**
     * `galaxy approach …` 的执行入口，返回给调试通道的一行回执。
     *
     * @param command 解析器给出的指令
     * @return 一行中文回执（含实际用的星系 id 与总时长），写进 `send-command.ps1` 的输出
     */
    private fun playGalaxyApproachDemoLine(command: DebugCommand.PlayGalaxyApproachDemo): String {
        if (space == null) return "WARP: 舞台还没就绪，逼近演示没法跑（先 `stage open` 或按界面上的沉浸按钮）"
        startDebugApproach(command.galaxyId, command.speed)
        val galaxyId = debugApproachGalaxyId ?: return "WARP: 演示启动失败（没有可贴脸的星系）"
        val seconds = WarpApproachTimeline.WINDOW_SECONDS / debugApproachSpeed
        return "WARP: 逼近演示开始 星系=$galaxyId 倍率=${"%.2f".format(Locale.US, debugApproachSpeed)} " +
            "时长=${"%.1f".format(Locale.US, seconds)} s（六段：光点 10→6 / 光斑 6→3 / 模型 3→2.4 / 贴脸 2.4→0.6 / 拉线 0.6→0.05 / 白闪换天）"
    }

    /**
     * `galaxy approach off` 的执行入口。
     *
     * @return 一行中文回执；本来就没在跑也返回成功（幂等，脚本可以无脑收尾）
     */
    /**
     * `galaxy sky [星系id]` 的执行入口：烘一次内部天图并回报读数。
     *
     * 只走 `GalaxySkyTextureCache`（与真实跃迁换天同一个入口），所以这条指令验的
     * 就是产品路径本身：出图、耗时、日志里的 `来源=` 与锚点读数。它**不**换天。
     *
     * @param requested 玩家给的星系 id；`null` 时用固定演示 id
     * @return 一行中文回执
     */
    private fun bakeGalaxySkyLine(requested: String?): String {
        val galaxyId = requested ?: DEMO_SKY_GALAXY_ID
        val source = InteriorSkyRadianceSource.of(galaxyId)
        val poleMagnitude = source.magnitudeOfPole()
        val order = GalaxySkyBakeOrder.entry(galaxyId)
        GalaxySkyTextureCache.request(order)
        // 顺带落一张 PNG：这条指令的验收对象是"图上有没有一条带"，光看耗时看不出来
        debugSkyDumpKey = order.key
        return "GALAXY-SKY: 已排入烘焙 星系=$galaxyId 键=${order.key} 锚点=北银极 $poleMagnitude mag" +
            "（子项目积分器 + 未分辨星光底光，出图耗时看 `GALAXY-SKY` 日志）"
    }

    /**
     * `galaxy sky` 要的那张天图烘好后就落盘（每帧调；没有待导出时是一次 `null` 判断）。
     *
     * 用 [GalaxySkyTextureCache.peek] 而不是 `takeReady`：取走会让缓存少一张，
     * 之后真实换天得重烘（模拟器实测 9.3 s）。
     */
    private fun dumpRequestedSkyIfReady() {
        val key = debugSkyDumpKey ?: return
        val bitmap = GalaxySkyTextureCache.peek(key) ?: return
        debugSkyDumpKey = null
        dumpGalaxySkyBitmap(bitmap, key)
    }

    /**
     * `sky follow status` 的读数（只读）。
     *
     * 读的是**跟随层自己**的账（跟踪中哪个星系、当前桶键、窗外已是哪张、待换哪张），
     * 不是从 `FlightSession` 反推 —— 反推出来的东西和"真的在跟"是两件事。
     */
    private fun skyFollowStatusLine(): String {
        if (!skyFollow.isTracking) {
            return "SKY-FOLLOW: 未跟踪（窗外剖面=$appliedSkyProfile 程序化星系=$appliedProceduralGalaxyId）"
        }
        return "SKY-FOLLOW: ${skyFollow.statusText()} 里程=${"%.3f".format(lastOdometerLightYears)} ly"
    }

    /**
     * `galaxy boundary [status|cross]` 的回执。
     *
     * `status` 只读（是否跟踪 / 原始半径 / 边界 / 已飞里程），
     * `cross` 走产品入口 [FlightSession.crossGalaxyBoundary] —— 它后面接的就是
     * `advanceGalaxyDeparture` 的"非空 → null"判据，所以回执之后 1 帧内就该看到
     * `GALAXY-DEPARTURE: 开始`。取证时用它代替"真的往外飞几小时"。
     *
     * @param force `true` = 立即清层级（`cross`）；`false` = 只读一行（`status`）
     */
    private fun galaxyBoundaryLine(force: Boolean): String {
        val session = flight ?: return "GALAXY-BOUNDARY: 没有飞行会话（还没进场景）"
        if (force) {
            val before = session.location.galaxyId
                ?: return "GALAXY-BOUNDARY: 本来就不在星系内（层级=${session.location.describe()}），无事可做"
            val crossed = session.crossGalaxyBoundary()
            if (!crossed) return "GALAXY-BOUNDARY: 清层级失败（星系=$before 层级=${session.location.describe()}）"
            Log.i(
                TAG_EDITOR_HOST,
                "GALAXY-BOUNDARY: 调试强制越界 星系=$before → 层级=${session.location.describe()}",
            )
            return "GALAXY-BOUNDARY: 已按盘外规则清层级（星系=$before → ${session.location.describe()}），" +
                "下一帧应看到离别开始"
        }
        if (!galaxyBoundaryOdometry.isTracking) {
            return "GALAXY-BOUNDARY: 未跟踪（所在星系=${session.location.galaxyId ?: "-"}）"
        }
        return "GALAXY-BOUNDARY: 星系=${galaxyBoundaryOdometry.galaxyId}" +
            " 半径=${"%.3f".format(galaxyBoundaryOdometry.rawRadiusKpc)} kpc" +
            " 边界=${"%.3f".format(galaxyBoundaryOdometry.boundaryRadiusKpc)} kpc" +
            " 越界=${galaxyBoundaryOdometry.hasLeftDisk()}" +
            " 里程=${"%.3f".format(lastBoundaryOdometerLightYears)} ly"
    }

    /**
     * `galaxy chart [on|off]` 的处理：建 / 显隐 / 读状态（P0 探针，见 `GalaxyDistanceChart`）。
     *
     * ## 为什么摆位要用"房间朝向"
     *
     * 探针要落在大舷窗里，而舷窗与房间都是 Stage 坐标。`headingDirection()` 是船头在
     * **天球**里的方向（由 `R` 决定，转向时窗外星空扫过、房间里的几何不动）——
     * 拿它摆几何，转一次向探针就会跑到墙后面去。所以取 `headingInRoom()`（`Δ · (−Z)`）。
     *
     * ## 为什么每次都重新摆位
     *
     * 眼位会随风挡 / 玩家位置变（模拟器里恒定，真机不恒定）。重新摆位只写一次变换，
     * 比"建件时算好"更稳，也不会因为玩家走动让 6 km 那块板跑出窗口。
     *
     * @param visible `true` 建（首次）/ 显示、`false` 隐藏、`null` = 只读状态
     * @return 一行给人看的结果
     */
    private fun galaxyDistanceChartLine(visible: Boolean?, distancesM: List<Float>): String {
        val space = space ?: return "失败：舞台还没就绪（先 `stage open` 或按界面上的沉浸按钮）"
        if (distancesM.isNotEmpty()) {
            if (distancesM.size > MAX_CHART_PANELS) {
                return "失败：`galaxy chart` 最多 ${MAX_CHART_PANELS} 块板（收到 ${distancesM.size} 个距离）"
            }
            // 距离烘在顶点里：换一套距离只能重建（先释放旧的，避免两套同时挂在世界里）
            runCatching { galaxyDistanceChart?.close() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "GALAXY-CHART: 重建前释放失败 -> ${it.message}") }
            galaxyDistanceChart = null
        }
        val existing = galaxyDistanceChart
        if (visible != true) {
            if (existing == null) return "GALAXY-CHART: 还没建（`galaxy chart on` 建一次）"
            if (visible == false) existing.setVisible(false)
            return existing.describe()
        }
        val content = content ?: return "失败：场景容器还没绑上（先 `stage open`）"
        val chart =
            existing
                ?: GalaxyDistanceChart(
                    content = content,
                    universeWorld = { space.sharedUniverseWorldRoot() },
                    panels = if (distancesM.isEmpty()) CHART_PANELS else chartPanelsFor(distancesM),
                ).also { galaxyDistanceChart = it }
        val eye = currentEyePositionM()
        val viewport = largestWindowViewport()
        val forward =
            viewport
                ?.let { Vector3((it.centerM.x - eye.x).toFloat(), (it.centerM.y - eye.y).toFloat(), (it.centerM.z - eye.z).toFloat()) }
                ?.takeIf { it.length() > CHART_MINIMUM_FORWARD_LENGTH_M }
                ?: (flight?.state?.value?.headingInRoom() ?: Vec3.FORWARD).toVector3()
        val scale = chartAngularScaleOf(eye, viewport) ?: 1f
        chart.show(eye.toVector3(), forward, scale)
        chart.setVisible(true)
        return chart.describe()
    }

    /**
     * `surface depth [on|off] [distance <m>]` 的回执：V3 深度精度图卡（一屏一个距离的三格）。
     *
     * ## 为什么每次都要重新摆位
     *
     * 眼位与窗位都可能在两次指令之间改变（真机上会走、模拟器里恒为 0）。重新摆位只写一次变换，
     * 比"建件时算好"稳，也保证四档距离的截图落在**同一个窗心**上，才比得出来。
     *
     * ## 为什么换距离时必须重建
     *
     * 距离烘在顶点里（`z = −d`、半边长 `= d·tan 半角`），改缩放改不了它；
     * 不重建就会出现"读数说 40 km、画面上还是 1 km 那一套"的静默错误。
     * 判据方向（[DebugCommand.ShowDepthPrecisionChart.nearBehind]）同样烘在顶点里，理由一样。
     *
     * @param visible `true` 建（首次）/ 显示、`false` 隐藏、`null` = 只读状态
     * @param distanceM 这一屏的距离（米）；`null` = 沿用当前，没建过则取默认 1 km
     * @param nearBehind `true` = 蓝块退到红块后面（深度测试对照）；`null` = 沿用当前
     * @param hostInRoom `true` = 只挂房间容器、不迁进宇宙世界（渲染路径的分层对照）；`null` = 沿用当前
     * @param separationM 覆盖三格的间隔（米，`0` = 完全共面）；`null` = 沿用当前，没建过则用三档
     */
    private fun depthPrecisionChartLine(
        visible: Boolean?,
        distanceM: Float?,
        nearBehind: Boolean? = null,
        hostInRoom: Boolean? = null,
        separationM: Float? = null,
    ): String {
        val space = space ?: return "失败：舞台还没就绪（先 `stage open` 或按界面上的沉浸按钮）"
        val requested = distanceM ?: depthPrecisionChartDistanceM ?: DEFAULT_DEPTH_CHART_DISTANCE_M
        val requestedBehind = nearBehind ?: depthPrecisionChartNearBehind ?: false
        val requestedRoom = hostInRoom ?: depthPrecisionChartHostInRoom ?: false
        val requestedSeparation = separationM ?: depthPrecisionChartSeparationM
        val rebuild =
            depthPrecisionChart != null &&
                (
                    requested != depthPrecisionChartDistanceM ||
                        requestedBehind != depthPrecisionChartNearBehind ||
                        requestedRoom != depthPrecisionChartHostInRoom ||
                        requestedSeparation != depthPrecisionChartSeparationM
                )
        if (rebuild) {
            runCatching { depthPrecisionChart?.close() }
                .onFailure { Log.w(TAG_EDITOR_HOST, "DEPTH-CHART: 重建前释放失败 -> ${it.message}") }
            depthPrecisionChart = null
        }
        val existing = depthPrecisionChart
        if (visible != true) {
            if (existing == null) return "DEPTH-CHART: 还没建（`surface depth on` 建一次）"
            if (visible == false) existing.setVisible(false)
            return existing.describe()
        }
        val content = content ?: return "失败：场景容器还没绑上（先 `stage open`）"
        val eye = currentEyePositionM()
        val viewport = largestWindowViewport()
        val halfAngleDeg = depthChartHalfAngleDeg(eye, viewport)
        val chart =
            existing
                ?: DepthPrecisionChart(
                    content = content,
                    universeWorld = { space.sharedUniverseWorldRoot() },
                    distanceM = requested.toDouble(),
                    halfAngleDeg = halfAngleDeg,
                    nearBehind = requestedBehind,
                    hostInRoom = requestedRoom,
                    separationOverrideM = requestedSeparation?.toDouble(),
                ).also { depthPrecisionChart = it }
        depthPrecisionChartDistanceM = requested
        depthPrecisionChartNearBehind = requestedBehind
        depthPrecisionChartHostInRoom = requestedRoom
        depthPrecisionChartSeparationM = requestedSeparation
        val forward =
            viewport
                ?.let { Vector3((it.centerM.x - eye.x).toFloat(), (it.centerM.y - eye.y).toFloat(), (it.centerM.z - eye.z).toFloat()) }
                ?.takeIf { it.length() > CHART_MINIMUM_FORWARD_LENGTH_M }
                ?: (flight?.state?.value?.headingInRoom() ?: Vec3.FORWARD).toVector3()
        // 先显隐再摆位：`show()` 的回执里带着 `可见=`，反过来的话刚建好的那一屏会读成"可见=false"
        chart.setVisible(true)
        val result = chart.show(eye.toVector3(), forward)
        Log.i(TAG_EDITOR_HOST, "DEPTH-CHART: $result")
        return result
    }

    /**
     * `surface mm ...` 的回执：毫米档读数（设计见 `docs/design/millimeter-tier.md` §4.2）。
     *
     * ## 为什么不做成"图卡"
     *
     * 毫米档是**算术契约**（30 m 半径 / 1 mm 量子 / 让位 / 可见特征），不是一屏可数的像素；
     * 它的画面取证已由 `surface depth 30 sep 0.001 behind` 覆盖（那才是"分不分得开"的判据）。
     * 这里只把数字打出来，保证**文档里的公式和运行时用的是同一个**。
     *
     * ## 为什么状态与落位分两行
     *
     * 两件事会给出相反的直觉：30 m 掠射仍可画（让位只有几毫米），
     * 而 100 m 正对可画、掠射必须拒。写成一行会被读成同一件事。
     */
    private fun millimeterTierLine(command: DebugCommand.ShowMillimeterTier): String {
        val distanceM = command.distanceM ?: MillimeterTier.RADIUS_M
        val cosine = command.incidenceCosine ?: 1.0
        val angleRad = command.angularTexelRad ?: DEFAULT_MILLIMETER_TIER_ANGLE_RAD
        val placement = shellPlacementLine(distanceM, cosine)
        val audit = command.usedNormalOffsetMm?.let { usedMm ->
            MillimeterTier.auditShell(distanceM, cosine, usedMm / 1_000.0).describe()
        }
        if (command.placementOnly) {
            val text = if (audit == null) placement else "$placement\n$audit"
            Log.i(TAG_EDITOR_HOST, "MM-SHELL: $text")
            return text
        }
        val status = MillimeterTier.describeStatus(distanceM, angleRad, cosine)
        val text = buildString {
            append(status).append('\n').append(placement)
            if (audit != null) append('\n').append(audit)
        }
        Log.i(TAG_EDITOR_HOST, "MM-TIER: $text")
        return text
    }

    /**
     * `surface pin ...` 的回执：T3 流式调度探针（驱动代码见 `debug/probe/surface/TerrainStreamProbe`）。
     *
     * ## 为什么拆成"起一次 / 读回执"两条
     *
     * 装配 9 份 625 顶点网格在模拟器上约 0.5 s/份，跑三段还要一百多帧；同步等会把这条
     * 调试 HTTP 请求拖到超时（调试服务器是单线程的，一卡整条通道都没响应）。
     * 所以 `run` 只启动任务，结果留在探针里，再发一次裸的 `surface pin` 读整段回执。
     *
     * ## 为什么容器换了要重建探针
     *
     * 探针的槽位池把实体挂在 `SpatialViewContent` 上。Stage 重建会换容器，
     * 旧容器上的实体已随场景死掉（BUG-0091 的形态：指向已关资源的实体），
     * 所以按 content 身份判一次，换了就丢掉旧探针。
     *
     * @param command `surface pin` 的解析结果（`run` = 起一次，否则读回执）
     */
    private fun terrainPinningLine(command: DebugCommand.ShowTerrainPinning): String {
        val content = content ?: return "失败：场景容器还没绑上（先 `stage open`）"
        if (terrainStreamProbe == null || terrainStreamProbeContent !== content) {
            terrainStreamProbe?.cancel()
            terrainStreamProbe = TerrainStreamProbe(content)
            terrainStreamProbeContent = content
        }
        val probe = terrainStreamProbe ?: return "失败：探针没建起来"
        if (!command.run) {
            val text = probe.lastReport()
            Log.i(TAG_EDITOR_HOST, "T3-PIN: $text")
            return text
        }
        val scope =
            terrainStreamProbeScope
                ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
                    terrainStreamProbeScope = it
                }
        val text =
            probe.start(
                scope = scope,
                hoverAltitudeM = command.hoverAltitudeM,
                cruiseAltitudeM = command.cruiseAltitudeM,
                framesPerPhase = command.framesPerPhase,
                slotCapacity = command.slotCapacity,
            )
        Log.i(TAG_EDITOR_HOST, "T3-PIN: $text")
        return text
    }

    /**
     * 换地形自阴影数据源（`horizon <度|off|bake>`），返回一行回执。
     *
     * 只写 [terrainHorizonControls]，不碰 rig / 池子：下一次 `ensure` 自然会产出新图，
     * 绑定与取样基重写仍是 `pumpHorizonShadow` 那一条唯一入口（不在指令里抄第二份）。
     */
    private fun setTerrainHorizonLine(command: DebugCommand.SetTerrainHorizon): String {
        terrainHorizonControls.forceElevationDeg(command.elevationDeg)
        terrainHorizonSource()
        val text =
            if (command.elevationDeg == null) {
                "地平线图：回真烘焙（下一个位移阈值出第一张图）"
            } else {
                "地平线图：强制常量仰角 ${"%.1f".format(Locale.US, command.elevationDeg)}°" +
                    if (command.elevationDeg == 0f) "（= 无遮挡，B1/B7 的基准帧）" else "（= 全遮挡，只剩环境光）"
            }
        Log.i(TAG_EDITOR_HOST, "HORIZON-CMD: $text")
        return text
    }

    /**
     * 地平线图读数（`horizon`）：模式 / 上次烘焙耗时与序号 / 已绑定张数 / 当前图中心。
     *
     * 烘焙耗时那一项是判据 B8（≤ 40 ms）的唯一直接证据；绑定张数是 B1 的"有没有绑上"的
     * **辅助**证据（真正的判据仍然只有画面，见设计文档 §8）。
     */
    private fun terrainHorizonLine(): String {
        val forced = terrainHorizonControls.forcedElevationDeg
        val mode =
            when {
                forced == null -> "真烘焙"
                forced == 0f -> "常量 0°（无遮挡）"
                else -> "常量 ${"%.1f".format(Locale.US, forced)}°"
            }
        val bake =
            if (terrainHorizonControls.lastBakeSerial == 0L) {
                "还没烘过"
            } else {
                "用时=${"%.1f".format(Locale.US, terrainHorizonControls.lastBakeMillis)}ms " +
                    "序号=${terrainHorizonControls.lastBakeSerial}"
            }
        val rigText = terrainSurfaceRig?.horizonReadout() ?: "T3 未装配（贴地带没接管）"
        val text = "地平线图：模式=$mode 烘焙=$bake $rigText"
        Log.i(TAG_EDITOR_HOST, "HORIZON: $text")
        return text
    }

    /**
     * 把**天球方向**换成**画圈用的世界（Stage）方向**。
     *
     * 两条辅助圈（逃逸圈 / 世界视界线）的顶点直接就是世界方向，不再被天球旋转二次施加
     * （BUG-0145），所以这里必须显式补上"从巡航系到 Stage"的那一步。
     * 判据与两条路径的推导见 [SkyRingAxis.worldAxis]（纯函数，有 JVM 锁）。
     *
     * @param skyRotation 这一帧飞行姿态给出的天球旋转（与 `applySkyOrientation` 同源）
     * @param skyAxis 由 `SystemSkyFromCruise.stageDirectionOf` 得到的**天球**方向
     * @param awayFromBody true = 背离天体（逃逸圈）；false = 指向天体（视界线）
     * @return 单位化的 Stage 方向
     */
    private fun ringWorldAxis(
        skyRotation: FlightQuat,
        skyAxis: Vec3,
        awayFromBody: Boolean,
    ): Vec3 =
        SkyRingAxis.worldAxis(
            skyAxis = skyAxis,
            skyRotation = skyRotation,
            groundUpStage = lastGroundUpStage,
            groundSkyActive = space?.isGroundSkyActive() == true,
            awayFromBody = awayFromBody,
        )

    /**
     * 当前场景的物体清单（`scene objects`）。
     *
     * 读的是本帧容器里**实际存在**的实体，不是"应该有什么"：所以它既能回答
     * "那个东西建出来了没有"，也能回答"是不是多建了一份"。
     *
     * @return 多行读数；容器还没就绪时是一行说明（不是异常）
     */
    private fun sceneObjectsLine(): String {
        val snapshot = sceneObjectSnapshot()
            ?: return "SCENE 物体 · 场景容器还没就绪（Stage 尚未 attach），读数不可用"
        return SceneObjectInventory.describe(snapshot)
    }

    /**
     * 开关周期日志（`scene objects log ...`），并回报当前状态。
     *
     * @param enabled `true` = 开；`false` = 关；`null` = 只读
     * @param intervalSeconds 新间隔（秒）；`null` = 不改
     * @return 一行回执（含"当前是否开着 / 间隔 / 这次会数到几类"）
     */
    private fun setSceneObjectLogLine(enabled: Boolean?, intervalSeconds: Float?): String {
        if (intervalSeconds != null) {
            sceneObjectLogIntervalSeconds =
                intervalSeconds.coerceIn(SCENE_LOG_MIN_INTERVAL_SECONDS, SCENE_LOG_MAX_INTERVAL_SECONDS)
        }
        if (enabled != null) {
            val turningOn = enabled && !sceneObjectLogEnabled
            sceneObjectLogEnabled = enabled
            // 刚打开时立刻打一份：等 2 s 才出现第一行会让人以为没生效。
            if (turningOn) sceneObjectLogLastNanos = 0L
            if (!enabled) sceneObjectLogLastNanos = 0L
        }
        val state = if (sceneObjectLogEnabled) "开" else "关"
        val kinds = sceneObjectSnapshot()?.buckets?.size
        val kindsText = kinds?.let { "$it 类已实例化" } ?: "容器未就绪"
        return "SCENE-LOG · 状态=$state 间隔=%.1fs · %s".format(
            Locale.US,
            sceneObjectLogIntervalSeconds,
            kindsText,
        )
    }

    /**
     * 每帧检查周期日志是否到期；到期就按类别打一行。
     *
     * ## 为什么放在 [drainDebugCommands] 里
     *
     * 那条路径**每帧无条件**被调用（`UniverseStage` 的帧循环，BUG-0094 之后不再依赖飞行会话），
     * 而周期日志同样不该依赖"有没有起飞"。重复调用的代价只是两次 `nanoTime` 比较。
     *
     * 只在开着时才算快照：`scene objects` 要遍历整棵实体树，常态下（探针关着）
     * 一帧都不该碰它。
     */
    private fun tickSceneObjectLog() {
        if (!sceneObjectLogEnabled) return
        val now = System.nanoTime()
        val intervalNanos = (sceneObjectLogIntervalSeconds * NANOS_PER_SECOND).toLong()
        if (sceneObjectLogLastNanos != 0L && now - sceneObjectLogLastNanos < intervalNanos) return
        sceneObjectLogLastNanos = now
        val snapshot = sceneObjectSnapshot() ?: return
        Log.i(TAG_EDITOR_HOST, SceneObjectInventory.logLine(snapshot))
    }

    /**
     * 读一份场景快照（容器未就绪时 `null`）。
     *
     * 眼位用 [currentEyePositionM]：方位 / 仰角 / 最近距离全以玩家眼睛为原点，
     * 与"玩家看到的东西在哪个方向"是同一个口径。
     */
    private fun sceneObjectSnapshot(): SceneObjectSnapshot? =
        SceneObjectProbe.snapshot(content, currentEyePositionM())

    /**
     * 两条天空圈的读数（`ring` / `ring status`）：轴指向哪儿、半角多少。
     *
     * ## 为什么只打印"轴"就够
     *
     * 旧版打印过"基准轴 / 转后轴"两个量 —— 那正是 BUG-0145 的形态：圈实体被塞进
     * `rig.rotatingEntities`，顶点是 Stage 方向却又被天球旋转转了一次，于是"算出来的"
     * 和"画出来的"不是同一个方向。结构性修法之后圈**不进**旋转集合，顶点方向就是
     * 画面方向，两列恒等，留着反而是误导。
     *
     * - `轴`：网格顶点所在的世界（Stage）方向；
     * - `与上`：`轴 · 当地天顶`。判据是逃逸圈 ≈ **+1**（背离天体，朝上），
     *   视界线 ≈ **−1**（指向天体中心，朝下）。读数不是这两个数就是轴算错了。
     *
     * 只读，不改任何状态。
     */
    private fun ringStatusLine(): String {
        val universe = space
        if (universe == null) {
            val text = "RING: 窗外宇宙还没装（space = null），两条圈都没有画"
            Log.i(TAG_EDITOR_HOST, text)
            return text
        }
        val axes = universe.skyRingAxes()
        val up = lastGroundUpStage
        val text = buildString {
            append("RING: 天球旋转=").append(
                when (axes.skyFrameSource) {
                    SkyRingAxisFrame.NONE -> "未设置"
                    SkyRingAxisFrame.FLIGHT -> "飞行姿态"
                    SkyRingAxisFrame.GROUND -> "贴地覆盖"
                },
            )
            append(" 上Stage=").append(formatUnitVector(up))
            // 地法线 = 天体中心 → 玩家（外法线）转到 Stage。这是"上下"的**权威判据**：
            // 上 Stage 要经过 ENU 复合，地法线只乘 terrain/sky 那一个旋转，两者独立推导。
            val groundNormal = lastGroundNormalStage
            append(" 地法线Stage=").append(formatUnitVector(groundNormal))
            append(" · 逃逸圈 轴=").append(formatUnitVector(axes.escapeAxisStage))
            append(" 半角=").append(
                if (axes.escapeHalfAngleDegrees > 0f) {
                    "%.1f°".format(Locale.US, axes.escapeHalfAngleDegrees)
                } else {
                    "未设"
                },
            )
            // 判据（不许自证）：`与上` 是"轴 · 上Stage"，而轴就是由上 Stage 得来的 ⇒ 恒 ±1；
            // `与地法线` 才是"画出去的圈是否真的朝正上方"的独立读数。
            append(" 与上=").append(formatUnitDot(axes.escapeAxisStage, up))
            append(" 与地法线=").append(formatUnitDot(axes.escapeAxisStage, groundNormal))
            append(" · 视界线 显示=").append(if (horizonRingSettings.ringVisible) "开" else "关")
            append(" · 视界线 轴=").append(formatUnitVector(axes.horizonAxisStage))
            append(" 半角=").append(
                if (axes.horizonHalfAngleDegrees > 0f) {
                    "%.2f°".format(Locale.US, axes.horizonHalfAngleDegrees)
                } else {
                    "未设"
                },
            )
            append(" 与上=").append(formatUnitDot(axes.horizonAxisStage, up))
            append(" 与地法线=").append(formatUnitDot(axes.horizonAxisStage, groundNormal))
        }
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /**
     * `ring horizon on|off` 的执行：改"天体世界视界圈画不画"。
     *
     * 走的是平板设置页同一个写路径（[horizonRingSettings]）。回执必须写明
     * **限速与强制退巡航不受影响** —— 否则读数容易被读成"关掉视界就解除了限速"。
     *
     * @param visible `true` = 画线
     */
    private fun setHorizonRingVisibleLine(visible: Boolean): String {
        val changed = horizonRingSettings.setRingVisible(visible)
        val text =
            "RING: 天体视界圈 ${horizonRingSettings.label()}" +
                (if (changed) "（下一帧生效）" else "（本来就是）") +
                "；界内限速与强制退跃迁 / 超巡照旧生效"
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /**
     * `textscale small|standard|large` 的执行：改平板字号档位。
     *
     * 写的是 [textScaleSettings]（与设置页同一写路径）。真正的缩放发生在
     * `SettingsTablet` 把 `fontScale` 灌进 `TabletPanelDensity` 的那一步，
     * 所以回执里给出倍率，便于与"面板上的字变了没"对照。
     *
     * @param scale 目标档位
     */
    private fun setTabletTextScaleLine(scale: TabletTextScale): String {
        val changed = textScaleSettings.setScale(scale)
        val text =
            "TEXTSCALE: 平板字号 ${textScaleSettings.label()}" +
                (if (changed) "（下一帧重组生效）" else "（本来就是）")
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /** `textscale` 的只读读数：当前档位与倍率。 */
    private fun tabletTextScaleLine(): String {
        val text = "TEXTSCALE: 平板字号 ${textScaleSettings.label()}（只影响平板面板的 sp）"
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /**
     * `locale zh|en` 的执行：改界面语言。
     *
     * 写的是 [languageSettings]（与设置页同一写路径）。真正的切换发生在
     * `TabletShell` 用新的 locale 造 `Context` 的那一步，所以回执里写明
     * "下一帧重组生效"，并提醒日志 / 调试读数不受影响。
     *
     * @param language 目标语言
     */
    private fun setAppLanguageLine(language: AppLanguage): String {
        val changed = languageSettings.setLanguage(language)
        val text =
            "LOCALE: 界面语言 ${languageSettings.language.logName}" +
                (if (changed) "（下一帧重组生效）" else "（本来就是）") +
                "；日志与调试读数仍为中文"
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /** `locale` 的只读读数：当前语言。 */
    private fun appLanguageLine(): String {
        val text =
            "LOCALE: 界面语言 ${languageSettings.language.logName}" +
                "（平板界面文案；日志与调试读数固定中文）"
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /**
     * `preset flow|standard|fine` 的执行：应用画质预设。
     *
     * 预设**不存自己的状态**：这里写的是两个真正生效的设置（星空贴图 + 注视分区），
     * 与设置页点预设有同一条写路径。因此回执要把两项都打出来，让人能核对
     * "预设说的"和"设置里现在是的"是否一致。
     *
     * @param preset 目标档位
     */
    private fun applyGraphicsPresetLine(preset: GraphicsPreset): String {
        val emulator = EmulatorRuntime.isEmulator()
        val target = GraphicsPreset.targetOf(preset, emulator)
        val gazeChanged = foveationSettings.setGazePartitionEnabled(target.gazePartitionEnabled)
        val qualityChanged = skyQuality.select(target.quality)
        val text =
            buildString {
                append("PRESET: ").append(preset.title)
                append("（").append(if (emulator) "模拟器" else "真机").append("）")
                append(" → 贴图=").append(target.quality.title)
                append(" 注视分区=").append(if (target.gazePartitionEnabled) "开" else "关")
                append(" · 本次改动=")
                append(
                    when {
                        gazeChanged && qualityChanged -> "两项"
                        qualityChanged -> "贴图"
                        gazeChanged -> "注视分区"
                        else -> "无（本来就是这一档）"
                    },
                )
            }
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /** `preset` 的只读读数：当前两项设置推导出来是哪一档（可能是「自定义」）。 */
    private fun graphicsPresetLine(): String {
        val emulator = EmulatorRuntime.isEmulator()
        val preset =
            GraphicsPreset.presetOf(
                quality = skyQuality.quality,
                gazePartitionEnabled = foveationSettings.gazePartitionEnabled,
                emulator = emulator,
            )
        val text =
            buildString {
                append("PRESET: 当前=").append(preset?.title ?: "自定义")
                append(" · 贴图=").append(skyQuality.quality.title)
                append(" · 注视分区=")
                append(if (foveationSettings.gazePartitionEnabled) "开" else "关")
                append("（").append(if (emulator) "模拟器" else "真机").append("）")
            }
        Log.i(TAG_EDITOR_HOST, text)
        return text
    }

    /**
     * 薄壳落位一行。
     *
     * [MillimeterTier.placementFor] 的 `null` 有**两个**来源（超 1 km / 让位超 50 mm），
     * 只回 `null` 会让排查反过来猜是哪个判据没过；这里把两者分别算出来写清，
     * 并明确写"拒绝"，避免被读成"夹到上限顶上"（夹上限正好会重新引入闪烁）。
     */
    private fun shellPlacementLine(distanceM: Double, cosine: Double): String {
        val placement = MillimeterTier.placementFor(distanceM, cosine)
        if (placement != null) {
            return "薄壳：允许 深度让位=${formatMillimeters(placement.depthGapM)}" +
                " 法线让位=${formatMillimeters(placement.normalOffsetM)}" +
                "（d=${formatTierDistance(distanceM)} cos=${formatTierCosine(cosine)}）"
        }
        val rawOffsetM = MillimeterTier.requiredNormalOffsetM(distanceM, cosine)
        val reason =
            if (distanceM > MillimeterTier.THIN_SHELL_MAX_DISTANCE_M) {
                "距离 ${formatTierDistance(distanceM)} 超过 1 km 上限" +
                    "（这一距离的深度量子已是 ${formatMillimeters(MillimeterTier.quantumM(distanceM))}，不算薄壳了）"
            } else {
                "掠射让位 ${formatMillimeters(rawOffsetM)} 超过 " +
                    "${formatMillimeters(MILLIMETER_TIER_MAX_NORMAL_OFFSET_M)} 上限"
            }
        return "薄壳：拒绝 —— $reason；不许夹到上限（夹完照样闪）"
    }

    /** 毫米 / 距离 / 余弦文案见 `TelemetryText`。 */

    /**
     * 深度图卡的每格半角（度）：按窗孔填充率算，**大窗上会放大**。
     *
     * ## 为什么不直接复用 [chartAngularScaleOf]
     *
     * 那个函数只**缩**不**放**（`coerceIn(0.35, 1)`）：它的用途是"板别落到窗框外"。
     * 深度探针的判据要数**像素**（格心的纯色面积、红边宽度），窗越大格子越该大 ——
     * 不放大时在整墙风挡上只有 1.6°（约 30 px），红边 4 px，读数会被抗锯齿吃掉。
     *
     * ## 判据为什么取短边
     *
     * 窗通常是横长方形，收窄的约束来自短边；按宽边算格子会从上下被窗框切掉。
     *
     * @param eye 眼位（Stage 坐标，米）
     * @param viewport 窗面位姿；`null` = 还没有窗（退回设计基准半角）
     * @return 每格半角（度），夹在 [DEPTH_CHART_MIN_HALF_ANGLE_DEG]..[DEPTH_CHART_MAX_HALF_ANGLE_DEG]
     */
    private fun depthChartHalfAngleDeg(eye: Vec3, viewport: WindowViewport?): Double {
        if (viewport == null) return DepthPrecisionModel.CELL_HALF_ANGLE_DEG
        val dx = (viewport.centerM.x - eye.x).toDouble()
        val dy = (viewport.centerM.y - eye.y).toDouble()
        val dz = (viewport.centerM.z - eye.z).toDouble()
        val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        if (distance < CHART_MINIMUM_FORWARD_LENGTH_M) return DepthPrecisionModel.CELL_HALF_ANGLE_DEG
        val shorterHalfM = minOf(viewport.halfWidthM, viewport.halfHeightM)
        if (shorterHalfM <= 0.0) return DepthPrecisionModel.CELL_HALF_ANGLE_DEG
        val windowHalfAngleDeg = Math.toDegrees(kotlin.math.atan(shorterHalfM / distance))
        val scale = windowHalfAngleDeg * DEPTH_CHART_FILL_SHARE / DepthPrecisionModel.DESIGN_HALF_SPAN_DEG
        return (DepthPrecisionModel.CELL_HALF_ANGLE_DEG * scale)
            .coerceIn(DEPTH_CHART_MIN_HALF_ANGLE_DEG, DEPTH_CHART_MAX_HALF_ANGLE_DEG)
    }

    /**
     * 窗孔有多大的角度余量：把"窗面半高 / 半宽里较小的那个"换算成视角，再除以设计布局的半幅。
     *
     * ## 为什么必须按窗孔收
     *
     * 设计布局的半幅是 ±9°（偏移 7° + 板半角 2°）。这只窗实测 `准星↔窗心` 就有 9.7°，
     * 窗孔本身更窄 —— 不按窗孔收，四块板会落在窗外，"什么都没画出来"就成了假象。
     *
     * ## 为什么用半高而不是半宽
     *
     * 窗通常是横长方形：横向宽、纵向窄。收窄的约束一定来自**短边**，
     * 用宽边算会让板从上下两侧被窗框切掉。
     *
     * @param eye 眼位（Stage 坐标，米）
     * @param viewport 窗面位姿；`null` = 还没有窗
     * @return 0.35–1 的缩放；没有可用窗时返回 `null`（调用方按 1 处理）
     */
    private fun chartAngularScaleOf(eye: Vec3, viewport: WindowViewport?): Float? {
        if (viewport == null) return null
        val dx = (viewport.centerM.x - eye.x).toDouble()
        val dy = (viewport.centerM.y - eye.y).toDouble()
        val dz = (viewport.centerM.z - eye.z).toDouble()
        val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        if (distance < CHART_MINIMUM_FORWARD_LENGTH_M) return null
        val shorterHalfM = minOf(viewport.halfWidthM, viewport.halfHeightM)
        if (shorterHalfM <= 0.0) return null
        val halfAngleDegrees = Math.toDegrees(kotlin.math.atan(shorterHalfM / distance))
        // 设计布局的半幅（偏移 7° + 板半角 2°）= 9°；窗孔比它小就按比例收
        return (halfAngleDegrees / CHART_DESIGN_HALF_SPAN_DEGREES).toFloat().coerceIn(MINIMUM_ANGULAR_SCALE, 1f)
    }

    /** 半角最大的那扇窗（探针要落进去的那扇）。 */
    private fun largestWindowViewport(): WindowViewport? =
        scene
            ?.viewportSnapshot()
            ?.values
            ?.maxByOrNull { it.halfWidthM }

    /**
     * `sky procedural` 的回执：报告切没切、切到哪颗星系、天图是否已绑。
     *
     * 只是把 [runProceduralSkyDemo] 摆到指令通道上；换天本身仍走产品路径
     * （`requestSkySwap` 闪光），所以这条指令验的是同一条代码。
     */
    private fun applyProceduralSkyProbeLine(): String {
        if (appliedSkyProfile?.usesProceduralBackdrop == true) {
            return "SKY: 已经是程序化档（星系=${appliedProceduralGalaxyId ?: "-"}），不重复切"
        }
        if (warpTargetingOrBuild() == null) {
            return "失败：星图目标表还没建好（星表未就绪），切不了程序化档"
        }
        runProceduralSkyDemo()
        return if (appliedSkyProfile?.usesProceduralBackdrop == true) {
            "SKY: 已切到程序化档 星系=${appliedProceduralGalaxyId ?: "-"}（天图烘焙中，就绪后在闪光里换上）"
        } else {
            "失败：程序化档没切上（目标表里没有可用的星系？）"
        }
    }

    /**
     * `sky fail [星系id]` 的执行入口：把该星系天图判成烘不出来，看窗外会不会改黑底。
     *
     * 验的是产品判据（[ProceduralSkyFallback] → `dropProceduralSkyToBlack`），
     * 只是"失败"这件事由指令注入而不是真的 OOM。
     *
     * @param requested 玩家给的星系 id；`null` 时用窗外当前那颗
     * @return 一行中文回执
     */
    private fun skyBakeFailLine(requested: String?): String {
        val galaxyId = requested ?: appliedProceduralGalaxyId
        if (galaxyId == null) {
            return "失败：窗外不是程序化档，没有可判失败的天图（先 `sky procedural`）"
        }
        val key = GalaxySkyBakeOrder.entry(galaxyId).key
        GalaxySkyTextureCache.markFailedForDebug(key)
        // 与真实失败一致：只有这颗星系正是窗外那颗时才改黑底
        val dropped = appliedProceduralGalaxyId == galaxyId
        if (dropped) {
            space?.let { dropProceduralSkyToBlack(it, galaxyId, "调试注入：天图烘焙失败") }
        }
        return "SKY: 已把天图判为烘不出来 星系=$galaxyId 键=$key" +
            if (dropped) " → 已改黑底（等下一帧确认窗外不是上一星系的天）" else "（当前窗外不是它，不换天）"
    }

    private fun stopGalaxyApproachDemoLine(): String {
        val wasRunning = debugApproachGalaxyId
        stopDebugApproach()
        return if (wasRunning == null) "WARP: 本来没有逼近演示在跑" else "WARP: 逼近演示已停（星系=$wasRunning）"
    }

    /**
     * 把途中 impostor 描述摊成一颗 [VoidGalaxy]（**满亮** tint；亮度另走材质基色）。
     *
     * @param impostor [WarpSkyHandoff] 的占位描述
     */
    private fun approachVoidGalaxyTintOf(impostor: WarpSkyHandoff.ApproachImpostor): VoidGalaxy {
        val tint = GalacticSkyLayout.tintOfGalaxy(impostor.galaxyId)
        val morphology = GalacticSkyLayout.morphologyOfGalaxy(impostor.galaxyId)
        // **亮度不折进 tint**：占位的亮度每帧都变，折进顶点色就只能重建网格。
        // 现在它写进材质基色（`PortholeSpace.setVoidGalaxyImpostorLook`），逐帧零重建。
        return VoidGalaxy(
            direction = impostor.direction,
            halfAngleDegrees = impostor.halfAngleDegrees,
            tileIndex = galaxyTileOf(morphology),
            red = tint.red * 0.85f,
            green = tint.green * 0.85f,
            blue = tint.blue * 0.85f,
            label = impostor.galaxyId,
        )
    }

    /**
     * 清掉跃迁途中挂上的目的地星系占位。
     *
     * ## 为什么现在这么短
     *
     * 占位已经是**独立实体**（`PortholeSpace.showVoidGalaxyImpostor`），不再顶替虚空档的
     * 团成员层。所以"清占位"就只是隐藏自己那一份：不需要判断剖面、不需要把团成员装回去，
     * 也就不存在旧实现那种"记账清了、网格还在"的半清状态
     * （[BUG-0103](../../../docs/bugs/BUG-0103-galaxy-impostor-lingering-after-arrival.md) 的结构性修法）。
     */
    private fun clearWarpApproachImpostorIfNeeded() {
        if (warpApproachImpostorGalaxyId == null) return
        val clearedGalaxyId = warpApproachImpostorGalaxyId
        space?.clearVoidGalaxyImpostor()
        warpApproachImpostorGalaxyId = null
        Log.i(TAG_EDITOR_HOST, "WARP-APPROACH: 已清途中星系占位 星系=$clearedGalaxyId")
    }

    /**
     * 窗口内（10 s 逼近）该画的"光点 / 光斑"占位。
     *
     * ## 为什么要单独一条
     *
     * [WarpSkyHandoff] 只在**窗口之前**给 impostor（那时窗外还只是远方的点）。
     * 窗口一开，窗外要演"光点涨成光斑 → 光斑变暗露出模型"，这三段的角径与亮度
     * 由 [WarpApproachTimeline] 算，所以占位必须由这里按时间线给，而不是继续用
     * "匹配剩余秒"外推。
     *
     * ## 什么时候不画
     *
     * - 贴脸段之后（`glareHalfAngleDeg == 0`）：模型已经在窗外，光斑该消失了；
     * - `skySwapDue` 那一帧：白闪盖满 + 换天，任何占位都是多余的。
     *
     * @param galaxyId 目标星系 id（形态与色种子）；`null` 时返回 `null`
     * @param direction 目标方向（天球）；`null` 时返回 `null`
     * @param approach 本帧的逼近视觉；`null`（不在窗口内）时返回 `null`
     */
    private fun windowImpostorOf(
        galaxyId: String?,
        direction: Vec3?,
        approach: WarpApproachVisual?,
    ): WarpSkyHandoff.ApproachImpostor? {
        if (galaxyId == null || direction == null || approach == null) return null
        if (approach.skySwapDue) return null
        val halfAngleDeg =
            when (approach.stage) {
                WarpApproachStage.STAR_POINT -> approach.haloHalfAngleDeg
                WarpApproachStage.GLARE_COVER, WarpApproachStage.MODEL_REVEAL -> approach.glareHalfAngleDeg
                else -> 0f
            }
        if (halfAngleDeg <= 0f) return null
        return WarpSkyHandoff.ApproachImpostor(
            galaxyId = galaxyId,
            direction = direction,
            halfAngleDegrees = halfAngleDeg,
            progress = 1.0,
            // 显形段从 1 降到 0：光斑变暗 = 占位消失，露出底下的模型
            brightness = if (approach.stage == WarpApproachStage.MODEL_REVEAL) approach.glareIntensity else 1f,
        )
    }

    /**
     * 10 s 退出窗口一开始：提交目标星系程序化天（闪光换底）。
     *
     * 与抵达后的 [applySkyProfileOf] 共用 [applySkyProfileNow]；若已换过同一星系则早退。
     *
     * @param galaxyId 目标星系 id
     */
    private fun commitDestinationProceduralSkyAtWindow(galaxyId: String) {
        if (appliedSkyProfile == SkyProfile.PROCEDURAL && appliedProceduralGalaxyId == galaxyId) {
            warpSkyCommitRequestedGalaxyId = galaxyId
            return
        }
        appliedSkyProfile = SkyProfile.PROCEDURAL
        appliedProceduralGalaxyId = galaxyId
        warpSkyCommitRequestedGalaxyId = galaxyId
        GalaxySkyTextureCache.request(galaxyId)
        clearWarpApproachImpostorIfNeeded()
        val apply = {
            applySkyProfileNow(SkyProfile.PROCEDURAL, emptyList(), galaxyId)
        }
        val accepted = requestSkySwap(apply = apply)
        if (!accepted) {
            // 闪光忙：先标 pending，等 applyPendingProceduralSky / 下一帧再闪
            pendingProceduralGalaxyId = galaxyId
            apply()
        }
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-SKY: 窗口期提交程序化天 星系=$galaxyId 闪光切换=$accepted",
        )
        // TRACE-PROBE(P03) 跃迁窗口里真正提交换天：这是"跃迁途中换了几次天球"的计数点。
        FlightTrace.event(TraceChannel.SKY, TraceCounters.SKY_WARP_COMMIT) {
            "窗口期换天 星系=$galaxyId 闪光切换=$accepted"
        }
    }

    /**
     * 每帧把"该烘的天图"排进后台队列。
     * 只要已经锁定了跃迁目标，就知道要进哪个星系 —— 于是可以在充能 / 跃迁的那几秒里
     * 先把天图烘好，抵达时只剩一次 GPU 注册（亚帧级）。
     *
     * **只预烘、不改任何视觉状态**：当前窗外内容仍然由 [appliedSkyProfile] 决定。
     * （[advanceWarpSkyHandoff] 也会预烘；本函数保留给未走交接机的路径，如演示开关。）
     *
     * @param session 飞行会话（只读锁定目标与所在层级）
     */
    private fun prefetchProceduralSky(session: FlightSession) {
        val target = session.warpTarget() ?: return
        val galaxyId = destinationGalaxyIdOf(target) ?: return
        // 母星系有离线烘好的全景贴图，不必再烘
        if (galaxyId == HomeGalaxy.ID) return
        GalaxySkyTextureCache.request(galaxyId)
    }

    /**
     * 跃迁目标所属的星系 id（用于预烘天图）。
     *
     * 只有两种目标能定出星系：星系本身，以及它下面的行星系（`parentId` 就是星系）。
     * 星系团与星体返回 `null` —— 前者落在虚空，后者不改变所在层级。
     *
     * @param target 当前锁定的跃迁目标
     */
    private fun destinationGalaxyIdOf(target: WarpTarget): String? =
        when (target.kind) {
            WarpTargetKind.GALAXY -> target.id
            WarpTargetKind.PLANETARY_SYSTEM -> target.parentId
            else -> null
        }

    /**
     * 程序化天图烘好后，在**盖满那一帧**把它换到窗外（每帧一次，空跑很便宜）。
     *
     * 为什么不直接换：新贴图首次绑定要上传，且"换一片天"本身是可见突变 ——
     * 与画质切换共用同一条闪光路径（`requestSkySwap`），玩家看到的是过曝后的新天。
     */
    private fun applyPendingProceduralSky() {
        if (appliedSkyProfile?.usesProceduralBackdrop != true) return
        val galaxyId = pendingProceduralGalaxyId ?: return
        // 请求可能已经过期（0.3 s 窗口里又到了别的星系）：过期就丢，绝不把旧天换上去。
        // 判据用**已应用的剖面**而不是 `flight.location`：演示开关与场景重建都只改前者，
        // 拿飞行会话比会让待换的天图被误判为过期而丢掉
        if (appliedProceduralGalaxyId != galaxyId) {
            pendingProceduralGalaxyId = null
            return
        }
        // 烘不出来 / 绑不上去：改黑底（失败可能发生在剖面应用**之后**，所以每帧判一次）
        if (proceduralSkyBackdropOf(GalaxySkyBakeOrder.entry(galaxyId).key) ==
            ProceduralSkyFallback.Backdrop.BLACK_SKY
        ) {
            space?.let { dropProceduralSkyToBlack(it, galaxyId, "天图烘焙失败") }
            return
        }
        if (!GalaxySkyTextureCache.isReady(GalaxySkyBakeOrder.entry(galaxyId).key)) return
        if (proceduralSkySwapQueued) return
        val accepted =
            requestSkySwap(
                onAbandoned = { proceduralSkySwapQueued = false },
            ) {
                proceduralSkySwapQueued = false
                // 闪光期间层级可能又变了（0.3 s 窗口内的第二次事件）：以**当前剖面**为准，
                // 过期就什么都不做，绝不把旧星系的天绑回去
                if (appliedSkyProfile?.usesProceduralBackdrop != true ||
                    appliedProceduralGalaxyId != galaxyId
                ) {
                    pendingProceduralGalaxyId = null
                    return@requestSkySwap
                }
                val live = space ?: return@requestSkySwap
                pendingProceduralGalaxyId = null
                if (bindProceduralSkyTexture(live, GalaxySkyBakeOrder.entry(galaxyId))) {
                    Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: 闪光期间已换上程序化天图 星系=$galaxyId")
                } else {
                    Log.w(
                        TAG_EDITOR_HOST,
                        "GALAXY-SKY: 天图已烘好但未能绑定 星系=$galaxyId（保留当前底图）",
                    )
                }
            }
        // 上一次切换还在走：下一帧再试（待换的图仍留在缓存里）
        if (!accepted) return
        proceduralSkySwapQueued = true
        Log.i(TAG_EDITOR_HOST, "GALAXY-SKY: 天图就绪，等待闪光换底 星系=$galaxyId")
    }

    /**
     * 当前所在星系团的成员星系（虚空档的天图内容）。
     *
     * 团外深空（`clusterId == null`）返回**空列表**而不是"最近的团"：
     * 那时玩家周围几百 Mpc 里没有任何"这个团的其他星系"，凭空补几个是最容易看穿的假。
     *
     * @param location 飞船所在层级（只读）
     * @return 摊好的成员星系；拿不到团或团没有成员时为空
     */
    private fun voidGalaxiesOf(location: WarpLocation): List<VoidGalaxy> {
        val clusterId = location.clusterId ?: return emptyList()
        val cluster = warpTargeting?.targetById(clusterId) ?: return emptyList()
        // 停在团旁 vs 在团内自由飞：层级上完全一样（都是 clusterId != null && galaxyId == null），
        // 只有 `dockedStructureTarget` 能分开（§7.1 第 5b 步）。
        // 停在团旁 ⇒ 60° 靠近景（核心 + 成员 + 雾）；自由飞 ⇒ 四周散布的成员（VoidSkyLayout）。
        val docked = dockedStructureTarget?.takeIf { it.id == clusterId }
        if (docked != null && docked.kind == WarpTargetKind.GALAXY_CLUSTER) {
            // 与每帧那条路径同一个半角来源：剖面重铺（切回虚空档）不能把几何漂移丢掉
            val halfAngleDeg = dockedHalfAngleDeg()
            dockedCompositionHalfAngleDeg = halfAngleDeg
            return dockCompositionOf(docked, halfAngleDeg)
        }
        return VoidSkyLayout.galaxiesOf(cluster, membersOfCluster(cluster))
    }

    /**
     * 一个星系团在**目标表口径**下有哪些成员星系。
     *
     * ## 为什么优先问目标表
     *
     * 星图宇宙（`ChartUniverse`）每个星系群只收**一颗**中心星系（`/g0`），而程序化宇宙
     * 每个团生成 6 个（`-G1..-G6`）。两者 id 规则不同，**不能互相顶替**：
     * 用程序化那份去画虚空档，就会出现"窗外有 6 团光、星图上只有 1 个点、
     * 目标表里 6 个都查不到" —— 玩家锁不上、也飞不过去。
     *
     * 所以只要有目标表就按它来；目标表缺失（星表没读到、调试注入）时才退回程序化生成，
     * 那条降级路径本来就与程序化宇宙的目标表一致。
     *
     * @param cluster 星系团目标
     * @return 成员星系（顺序即目标表里的顺序）；团没有下级时为空
     */
    private fun membersOfCluster(cluster: WarpTarget): List<WarpTarget> =
        warpTargeting?.childrenOf(cluster.id)?.takeIf { it.isNotEmpty() }
            ?: ProceduralUniverse.galaxiesOf(cluster)

    /**
     * 展示一次**空中退出**：飞船没到目标就跳出跃迁，停在虚空。
     *
     * ## 必须清掉上一处抵达的天体层
     *
     * 抵达时挂上去的天体（中心天体 + 行星）属于**上一个**行星系。
     * 空中退出后飞船已经在星际 / 星系际虚空里，那些天体不在视野内了。
     * 不清的表现是"飞到虚空了，窗外还挂着刚才那个恒星系的行星" —— 最明显的穿帮。
     *
     * 因此这里做三件事：清窗外天体、清星体锁定候选（虚空里没有可锁的星体）、
     * 面板改成"跃迁中断"。
     *
     * @param record 空中退出记录（退出那一刻的状态 + 截断后的层级）
     * @param nextTarget 会话当前锁定目标（退出后可能已经重新捕获，仅用于日志）
     */
    private fun showVoidExitOf(record: VoidExitRecord, nextTarget: WarpTarget?) {
        arrivedSystem = null
        arrivedBodies = emptyList()
        // 虚空里没有任何"已加载好的天体"：下一次跃迁要从头预加载
        preloadedSystemId = null
        arrivalBodyPreload.clearActive()
        systemCruise = null
        cruiseStarDirection = null
        cruiseSystem = null
        cruiseArrivalDistanceAu = 0.0
        // 扑面跑到一半就中断：不清的话下一次抵达前会一直按旧距离重画天体
        arrivalApproachFarAu = 0.0
        arrivalApproachNearAu = 0.0
        arrivalApproachElapsedSeconds = null
        arrivalApproachRingStep = -1
        // 跃迁中断 / 出系：抵达定档一并撤掉，否则那颗星会被按上一处落点的终态层级挂着
        renderTierPump.releaseArrivalPin("离开行星系")
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        terrainFieldsByPlanetName.clear()
        centerTerrainFieldsBySystem.clear()
        warpSkyCommitRequestedGalaxyId = null
        clearWarpApproachImpostorIfNeeded()
        flight?.setSystemBodies(emptyList())
        space?.clearWarpExitBeacon()
        space?.clearOrbitRings()
        space?.clearSkyBodies()
        val where = record.location.describe()
        arrivalHeadline =
            "跃迁中断 · 未抵达 ${record.target?.name ?: "目标"}，停在$where（可继续跃迁）"
        Log.i(
            TAG_EDITOR_HOST,
            "VOID-EXIT: 未抵达 ${record.target?.name ?: "目标"} 停在$where" +
                " 速度=${"%.4f".format(record.state.velocity.magnitude())}km/s" +
                " 层级=${buildLocationChain(record.location).readout}" +
                " 下一目标=${nextTarget?.name ?: "-"}",
        )
    }

    /**
     * **开局落点**：太阳系 · 海王星轨道外侧（黄道面上方 70 AU），档位亚光速、目标未锁定。
     *
     * ## 为什么不是一个 `ArrivalRecord`
     *
     * 跃迁到站那条链会先预加载落点天体、再放闪光、再把目标由远及近收回
     * （`showArrivalOf`）。开局没有"从哪来"，这三件事都是纯噪声：
     * 玩家一睁眼就该已经在这里。所以这里只复刻"到站之后的状态"，不复制过程。
     *
     * ## 状态必须成组写
     *
     * 五件事缺一不可，缺哪个都有具体症状：
     *
     * | 字段 | 缺了会怎样 |
     * | --- | --- |
     * | `arrivedSystem` + `arrivedBodies` | 面板"已抵达"是空的，窗外也没有地球 |
     * | `flight.setSystemBodies` | 平板导航页列不出太阳系天体，锁定按钮永远灰着 |
     * | `systemCruise` + `cruiseSystem` | `advanceSystemCruise` 整段跳过：地球角径不随船位变 |
     * | `systemId = Sol`（层级） | 同上（第一句就 `return`），而且"所在层级"显示"星系内" |
     * | 轨道线 | 窗外只有行星没有轨道，样本系统失去演示意义 |
     *
     * 姿态与层级不在这里写：层级由 `FlightSession` 的 `initialLocation` 给定，
     * 姿态由 `buildLevel` 的 `A₀` 给定（它需要知道地球方向，而这里才知道天体表）。
     */
    private fun installOpeningSolarSystem() {
        installSystemScene(
            system = SolarSystem.SYSTEM,
            ship = SolarSystemOpening.cruise,
            centerDirection = SolarSystemOpening.STAR_STAGE_DIRECTION,
            headline = SolarSystemOpening.headline(),
            source = "OPENING",
        )
        Log.i(
            TAG_EDITOR_HOST,
            "OPENING: 太阳系 · 轨道外侧 地距=" +
                "${"%.0f".format(SolarSystemOpening.distanceToEarthAu() * 149_597_870.7)}km " +
                "地球半角=" +
                "${"%.2f".format(
                    arrivedBodies.getOrNull(SolarSystem.EARTH_INDEX + 1)?.halfAngleDegrees ?: 0f,
                )}°",
        )
    }

    /**
     * 把一套行星系按给定系内船位挂到窗外（开局 / 存档还原共用）。
     *
     * ## 为什么必须是同一个函数
     *
     * 开局与"重启后回到上一轮位置"对窗外的要求逐字相同：中心天体居中、行星按半长轴铺开、
     * 轨道线与行星同源、锁定候选与窗外逐位一致。两处各写一份必然漂移 ——
     * BUG-0057 那类"窗外那颗与锁定那颗不是同一颗"就是这样长出来的。
     *
     * 五件事一起写（见 [installOpeningSolarSystem] 的类注释表格），缺哪个都有具体症状：
     * `arrivedSystem` / `arrivedBodies` / `flight.setSystemBodies` /
     * `systemCruise` + `cruiseSystem` / 轨道线。
     *
     * ## 不写什么
     *
     * 层级（`FlightSession.initialLocation`）与姿态（`resetShipAttitude`）由调用方按自己的
     * 来源先定好：本函数只认"已经在某个系里、船位是多少"。
     *
     * @param system 行星系（生成器或手写来源，必须已确定不变）
     * @param ship 系内船位（AU，系内局部坐标，原点 = 中心天体）
     * @param centerDirection 系内局部 +Z 在天球上的方向（决定星空绕视轴的朝向）
     * @param headline 面板"已抵达"的一句话
     * @param source 日志前缀（`OPENING` / `SAVE`），用于区分这条摆位从哪来
     * @return 是否真的摆上了；`false` 表示这个系没有可画的天体（调用方应降级）
     */
    private fun installSystemScene(
        system: PlanetarySystem,
        ship: SystemCruiseState,
        centerDirection: Vec3,
        headline: String,
        source: String,
    ): Boolean {
        val arrivalAu = ship.distanceToStarAu()
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, centerDirection)
        if (bodies.isEmpty()) {
            // 理论上不会发生（生成器下限保证至少 1 个）。留下日志而不是静默留一个空天空：
            // 空天空会被误读成"渲染挂了"，排查方向完全不同。
            Log.w(TAG_EDITOR_HOST, "$source: ${system.id} 没有可画的天体，跳过摆位")
            return false
        }
        arrivedSystem = system
        arrivedBodies = bodies
        arrivalHeadline = headline
        // 预加载门已经不需要了：这条路径摆好时天体已经在这里，不存在"到了但还没生成完"
        preloadedSystemId = system.id
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, arrivalAu))
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = arrivalAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = ship,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            "$source: ${system.id} 船位=(${"%.6f".format(ship.xAu)}, " +
                "${"%.6f".format(ship.yAu)}, ${"%.6f".format(ship.zAu)})AU " +
                "日距=${"%.6f".format(arrivalAu)}AU " +
                "天体=${bodies.size} 轨道线=${orbitRingRefresh.drawnRingCount}",
        )
        return true
    }

    /**
     * 读存档并解析出一份**能真的还原窗外**的场景；解析不出来返回 `null`。
     *
     * 判据是"能不能重算出同一套天体"而不是"文件在不在"：
     *
     * | 情况 | 处理 |
     * | --- | --- |
     * | 没有存档 / 版本不符 / 字段损坏 | `null`（[FlightSaveCodec] 已经返回 `null`） |
     * | 只有星系 / 团层（没有行星系 id） | `null`：系内船位无从解释，半还原比不还原更糟 |
     * | 行星系 id 取不到系统 | `null` + 日志（生成器缺省时不应发生） |
     * | 系内船位退化（0 / 非有限） | `null`：0 AU 表示"在中心天体内部"，这是坏数据 |
     *
     * @return 可还原场景（含归一化后的星空基向量）；不可还原时 `null`
     */
    private fun resolveRestoredFlightScene(): RestoredFlightScene? {
        val save = flightSaveStore.read() ?: return null
        val systemId = save.address.systemId
        if (systemId == null) {
            Log.w(
                TAG_EDITOR_HOST,
                "SAVE: 存档层级只有星系层（${save.address.describe()}），没有系内船位可还原，走默认开局",
            )
            return null
        }
        val system = PlanetarySystemSources.systemOfOrNull(systemId)
        if (system == null) {
            Log.w(TAG_EDITOR_HOST, "SAVE: 行星系 $systemId 取不到（生成器不认领），走默认开局")
            return null
        }
        val ship = SystemCruiseState(save.systemPositionAu.x, save.systemPositionAu.y, save.systemPositionAu.z)
        val starDistanceAu = ship.distanceToStarAu()
        if (!starDistanceAu.isFinite() || starDistanceAu <= DEGENERATE_DISTANCE_AU) {
            Log.w(
                TAG_EDITOR_HOST,
                "SAVE: 系内船位退化（日距=${starDistanceAu}AU），存档不可用，走默认开局",
            )
            return null
        }
        val frameForward = normalizedOrForward(save.frameForward)
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, frameForward)
        if (bodies.isEmpty()) {
            Log.w(TAG_EDITOR_HOST, "SAVE: 行星系 ${system.id} 在存档船位没有可画的天体，走默认开局")
            return null
        }
        Log.i(
            TAG_EDITOR_HOST,
            "SAVE: 找到存档 ${save.describe()} → 可还原 ${system.id}（天体=${bodies.size}）",
        )
        return RestoredFlightScene(save = save, system = system, ship = ship, frameForward = frameForward)
    }

    /**
     * 把解析好的存档场景装到窗外的**产品**状态里（层级已由 `initialLocation` 给定）。
     *
     * 顺序有讲究：
     * 1. 先装天体层（`installSystemScene`）—— 失败就什么都不改，保持默认开局；
     * 2. 再摆船头 + 滚转（`resetShipAttitude`）—— 用存档的船体 +Y 作参考，重启前后姿态逐位一致；
     *    v1 存档没有 `upDirection`（零向量），退回"按世界竖直摆平"；
     * 3. 最后恢复锁定 —— 目标表里没有就降级成"未锁定"并记一行，不要凭空造一个目标。
     *
     * @param scene [resolveRestoredFlightScene] 的产物
     * @param session 刚建好的飞行会话（层级已经是存档那一份）
     * @return 是否恢复成功
     */
    private fun applyRestoredFlightScene(scene: RestoredFlightScene, session: FlightSession): Boolean {
        val save = scene.save
        val installed =
            installSystemScene(
                system = scene.system,
                ship = scene.ship,
                centerDirection = scene.frameForward,
                headline = "续上次位置 · ${scene.system.id}",
                source = "SAVE",
            )
        if (!installed) return false
        val heading = save.heading
        if (heading.length() > MINIMUM_DIRECTION_LENGTH) {
            // 滚转必须用存档的船体 +Y 作参考：只用船头会让 `facing` 按世界竖直重解，
            // 重启后翻滚与船体系方位 / 俯仰都和重启前不同（2026-11-22 实测差 56.56°）。
            // v1 存档没有这一项（零向量），此时退回旧的"按世界竖直摆平"。
            val upReference =
                if (save.upDirection.lengthSquared() > MINIMUM_DIRECTION_LENGTH_SQUARED) {
                    save.upDirection
                } else {
                    Vec3.UP
                }
            session.resetShipAttitude(FlightQuat.facing(heading, upReference))
        }
        val lockedId = save.lockedTargetId
        if (lockedId != null) {
            val target = warpTargeting?.targetById(lockedId) ?: chartTargetById(lockedId)
            if (target == null) {
                // 星表是后台解析的（1.8 MB），场景重建时常常还没就绪。留一个待办，
                // 等星表到了再补锁（见 `retryPendingLockRestore`）—— 直接放弃 = 玩家重启丢锁定。
                pendingLockRestoreId = lockedId
                pendingLockRestoreSeconds = 0f
                Log.i(
                    TAG_EDITOR_HOST,
                    "SAVE: 存档锁定的 $lockedId 此刻还解析不到（星表未就绪？），等就绪后补锁",
                )
            } else {
                registerChartGroupForLock(session, target)
                val locked = session.lockTarget(target)
                Log.i(
                    TAG_EDITOR_HOST,
                    "SAVE: 恢复锁定 $lockedId ${target.name} → ${if (locked) "成功" else "被拒（相位 / 可达性）"}",
                )
            }
        }
        Log.i(
            TAG_EDITOR_HOST,
            "SAVE: 已恢复 ${save.describe()} 天体=${arrivedBodies.size} " +
                "轨道线=${orbitRingRefresh.drawnRingCount}",
        )
        // 停靠位（`P4-D6d-2` / 审查 S4）：存档说这个船位是已停靠落点 ⇒ 先把地形地板切成
        // 5 m 并锁存，否则第一帧就被 100 m 地板顶回天上（症状是"回舱后必须重新降落"）。
        // 这里**只置标志与模式**，控制器要等首帧评估把目标天体填上才推（见 `restoreDockedPending`）。
        if (save.docked) {
            enterSurfaceMode(SurfaceContactMode.LANDING, "读档恢复停靠")
            landedLatched = true
            restoreDockedPending = true
            restoreDockedElapsedSeconds = 0f
            Log.i(
                TAG_EDITOR_HOST,
                "SAVE: 存档是停靠位（docked=1）→ 切换为降落模式，等首帧评估喂上目标天体后进 DOCKED",
            )
        }
        return true
    }

    /**
     * 补锁一帧：存档里的锁定要等星表解析完才可能解析到（1.8 MB，通常 1–3 s）。
     *
     * @param session 飞行会话（补锁成功时才写）
     * @param deltaSeconds 本帧秒数
     *
     * 行为：
     * - 没有待办 → 直接返回（每帧一次，开销是一次 null 判断）；
     * - 还解析不到 → 累计等待，超时后放弃并记一行 `SAVE` 日志（不无限挂）；
     * - 解析到了 → 按"点锁定"同一条路径补进去（注册到会话的目标表 + `lockTarget`）。
     */
    private fun retryPendingLockRestore(session: FlightSession, deltaSeconds: Float) {
        val pendingId = pendingLockRestoreId ?: return
        pendingLockRestoreSeconds += deltaSeconds
        if (pendingLockRestoreSeconds > FLIGHT_SAVE_LOCK_RETRY_TIMEOUT_SECONDS) {
            pendingLockRestoreId = null
            pendingLockRestoreSeconds = 0f
            Log.w(
                TAG_EDITOR_HOST,
                "SAVE: 等星表 ${FLIGHT_SAVE_LOCK_RETRY_TIMEOUT_SECONDS.toInt()} s 仍解析不到 $pendingId，" +
                    "放弃补锁（星表可能没装 / 目标 id 已变更）",
            )
            return
        }
        val target = chartTargetById(pendingId) ?: return
        pendingLockRestoreId = null
        pendingLockRestoreSeconds = 0f
        registerChartGroupForLock(session, target)
        val locked = session.lockTarget(target)
        Log.i(
            TAG_EDITOR_HOST,
            "SAVE: 星表就绪，补锁 $pendingId ${target.name} → ${if (locked) "成功" else "被拒（相位 / 可达性）"}",
        )
    }

    /**
     * 每帧检查是否该写盘（层级变化当场写，其余按 [FLIGHT_SAVE_INTERVAL_SECONDS]）。
     *
     * @param session 飞行会话（只读层级 / 锁定 / 姿态）
     * @param deltaSeconds 本帧秒数；`0` 表示纯刷新帧，不推进写盘计时
     */
    private fun persistFlightIfDue(session: FlightSession, deltaSeconds: Float) {
        val address = WarpAddress.of(session.location)
        val addressChanged = address != lastSavedAddress
        if (deltaSeconds > 0f) flightSaveElapsedSeconds += deltaSeconds
        if (addressChanged) {
            // 层级变了当场写：跃迁到站后立刻重启的窗口只有这几百毫秒
            flightSaveElapsedSeconds = 0f
            writeFlightSave(session, address, reason = "层级变化")
            return
        }
        if (flightSaveElapsedSeconds < FLIGHT_SAVE_INTERVAL_SECONDS) return
        // 只有真的写下去才清零计时：被跳过（跃迁途中 / 无坐标）时下一帧立刻重试，
        // 这样"跃迁结束"那一帧不必再等 3 s 才落盘
        if (writeFlightSave(session, address, reason = "定时")) flightSaveElapsedSeconds = 0f
    }

    /**
     * 把当前会话写成一份存档（P1-A7）。
     *
     * ## 位置解析不到时**不写**
     *
     * 团外深空这类层级在星图上没有坐标（`StarMapTargets.positionOfLocation` 返回 `null`）。
     * 这时如果写一个原点，重启后会把船"搬回银心" —— 比停留在上一次可解析的存档更错。
     * 所以只记一行日志、保留旧存档。
     *
     * @param session 飞行会话
     * @param address 当前层级（调用方刚算过）
     * @param reason 日志里的原因（`层级变化` / `定时`）
     * @return 是否真的写盘
     */
    private fun writeFlightSave(session: FlightSession, address: BodyAddress, reason: String): Boolean {
        // 跃迁 / 跃迁演出途中**不写盘**：这段时间会话里的"位置"是按跃迁速度累加的伪积分
        // （几秒就能累到 10⁹ AU），而层级还是出发地。存下去等于给下次启动留一份
        // "在太阳系里、离太阳 10⁹ AU"的坏存档，恢复后窗外所有天体都在无穷远。
        // 保留出发前的最后一份，重启回出发点 —— 对这个窗口来说也更合理。
        if (session.tier().isJump || session.warp.isInTransit) {
            return skipSave(
                reason = "跃迁途中",
                message = "档位=${session.tier().titleZh} 相位=${session.warp.phase}，" +
                    "位置是跃迁伪积分，保留上一份存档",
            )
        }
        val chartPosition = starMapHost.shipChartPositionOf(session.location)
        // **手写行星系优先**：`StarMapTargets.positionOfLocation` 把 `remnant:*` 解析成
        // "母星系 → 原点"，于是 936 ly 外的船帆座脉冲星会被当成"在银河系里"，
        // 返航目标在下一帧就被撤掉（2026-11-30 实测：先登记再撤销，`target find 太阳` 查不到）。
        val authoredPosition = AuthoredSystemPositions.of(session.location.systemId)
        val positionLy =
            authoredPosition
                ?: chartPosition?.let { UniversalPosition.ofMegaparsecs(it.x, it.y, it.z) }
                ?: if (address.galaxyId == HomeGalaxy.ID) {
                    UniversalPosition.ORIGIN
                } else {
                    return skipSave(
                        reason = "星图无坐标",
                        message = "层级 ${address.describe()} 在星图上没有坐标，保留上一次可解析的存档",
                    )
                }
        // 返航目标：飞出母星系才挂"指向原点"的动态目标；回来时换回开局那两条静态目标
        updateHomeReturnTargets(session, positionLy)
        val cruise = systemCruise
        if (cruise == null && address.systemId != null) {
            // 层级说"在某行星系旁"但没有系内船位：多半刚撤了系内所有权（跃迁 / 换系中途）。
            // 存 0 AU 等于把船写进中心天体内部 —— 保留上一份好存档，不写。
            return skipSave(
                reason = "无系内船位",
                message = "层级 ${address.describe()} 还没有系内船位，存 0 AU 会写进中心天体内部",
            )
        }
        // 系内船位必须落在"这个行星系还说得通"的范围里。1 ly 远大于任何一系的实际尺度
        // （太阳系直径 135 AU，奥尔特云 ~0.5 ly），而跃迁中途被强制掉档那一帧的伪速度
        // 会把船甩到 10⁷–10⁹ AU —— 那种数字存下来，恢复后窗外所有天体都在无穷远。
        if (cruise != null && cruise.distanceToStarAu() > FLIGHT_SAVE_MAX_SYSTEM_DISTANCE_AU) {
            return skipSave(
                reason = "系内船位异常",
                message = "系内船位=${"%.3e".format(cruise.distanceToStarAu())}AU 超出 " +
                    "1 ly（跃迁掉档遗留的伪速度？），保留上一份存档",
            )
        }
        val state = session.state.value
        val save =
            FlightSave(
                address = address,
                positionLy = positionLy,
                systemPositionAu =
                    DoubleVec3(cruise?.xAu ?: 0.0, cruise?.yAu ?: 0.0, cruise?.zAu ?: 0.0),
                heading = state.headingDirection(),
                upDirection = state.upDirection(),
                frameForward = cruiseStarDirection ?: Vec3.FORWARD,
                lockedTargetId = session.warpTarget()?.id,
                // 停靠位必须一起存：回舱会重建本类并读这份存档，位置回到了 5 m 落点，
                // 缺这一位就会被当成飞行态、被 100 m 地板顶上去（审查 S4）。
                docked = surfaceApproach.isDocked,
            )
        if (save == lastWrittenSave) {
            // 内容一字未变（站着不动 / 暂停）：不重复 commit，也不刷日志
            lastSavedAddress = address
            return true
        }
        val written = flightSaveStore.write(save)
        if (written) {
            lastSavedAddress = address
            lastWrittenSave = save
            lastSaveSkipReason = null
            Log.i(TAG_EDITOR_HOST, "FLIGHT-SAVE: 已写盘（$reason）${save.describe()}")
        } else {
            Log.w(TAG_EDITOR_HOST, "FLIGHT-SAVE: 写盘失败（$reason）${save.describe()}")
        }
        return written
    }

    /**
     * 跳过这一轮写盘并（只在原因变化时）记一行日志。
     *
     * @param reason 机器可读的短原因（用于"原因变了才记"的判断）
     * @param message 人能读懂的说明（为什么不写、保留了哪一份）
     * @return 恒为 `false`（调用方直接 `return skipSave(...)`）
     */
    private fun skipSave(reason: String, message: String): Boolean {
        if (lastSaveSkipReason != reason) {
            lastSaveSkipReason = reason
            Log.i(TAG_EDITOR_HOST, "FLIGHT-SAVE: 跳过写盘（$reason）—— $message")
        }
        return false
    }

    /**
     * 保持"返航目标"与船的全局位置一致（母星系在原点，无法静态存进目标表）。
     *
     * 只在**跨界那一帧**或**目标表重建之后**改目标表：`setHomeReturnTargets` 会整体替换
     * `WarpTargeting`，每帧调用会让锁定与检索缓存每帧失效。
     *
     * @param session 飞行会话（写目标表）
     * @param positionLy 船的全局位置（光年，原点 = 银河系中心）
     * @param force `true` = 即使"是否在母星系内"没变也重新登记一次（目标表刚重建时用）
     */
    private fun updateHomeReturnTargets(
        session: FlightSession,
        positionLy: UniversalPosition,
        force: Boolean = false,
    ) {
        val outside = positionLy.lengthLy > UniversalPosition.ORIGIN_TOLERANCE_LY
        val previous = homeReturnOutside
        if (!force && outside == previous) return
        homeReturnOutside = outside
        val targets = if (outside) HomeReturnTargets.of(positionLy) else baseHomeTargets
        session.setHomeReturnTargets(targets)
        // `target find` / `warp lock` 读的是字段 `warpTargeting`，不是会话里的那一份。
        // 只写会话会出现"能锁、但按名字找不到"的分叉（2026-11-25 实测），所以两张表一起写。
        syncReturnTargetsIntoLookupTable(targets)
        // 第一次判定（开局）不刷日志：那不是"回来了"，只是知道了自己在哪
        if (previous == null || previous == outside) return
        Log.i(
            TAG_EDITOR_HOST,
            if (outside) {
                "WARP: 已离开母星系（${"%.3f".format(positionLy.lengthLy)} ly）→ 返航目标指向原点 " +
                    "(${targets.joinToString { it.id }})"
            } else {
                "WARP: 已回到母星系内 → 撤掉指向原点的返航目标，换回开局静态表 " +
                    "(${targets.joinToString { it.id }})"
            },
        )
    }

    /**
     * 把返航目标并进**查询用**的目标表（字段 `warpTargeting`）。
     *
     * 存在的理由：`target find` / `warp lock` 读的是这张表，而返航目标只随船的全局位置
     * 变化、不来自星表。两张表不同步时，玩家能看到目标却按名字找不到它。
     *
     * 只替换"返航目标"这两条：其余 8000 条是星表产物，原样保留（同一个列表实例）。
     *
     * @param targets 新的返航目标；空 = 从查询表里撤掉
     */
    private fun syncReturnTargetsIntoLookupTable(targets: List<WarpTarget>) {
        val current = warpTargeting ?: return
        val kept = current.targets.filterNot { HomeReturnTargets.isReturnTarget(it.id) }
        if (kept.size == current.targets.size && targets.isEmpty()) return
        warpTargeting = WarpTargeting(kept + targets)
    }

    /**
     * 方向向量的"能用就用、不能用退回 +Z"归一化（存档里的姿态 / 基向量可能是坏数据）。
     *
     * @param direction 存档里的方向（可能零长 / 含 NaN）
     * @return 单位向量；不可用时 [Vec3.FORWARD]
     */
    private fun normalizedOrForward(direction: Vec3): Vec3 {
        val length = direction.length()
        if (!length.isFinite() || length <= MINIMUM_DIRECTION_LENGTH) return Vec3.FORWARD
        return Vec3(direction.x / length, direction.y / length, direction.z / length)
    }


    /**
     * 展示一次抵达：按**落点**生成行星系并挂到窗外，同时刷新面板"已抵达"小节。
     *
     * ## 按落点而不是按锁定目标
     *
     * 锁定的可能是星系团 / 星系，但飞船实际停靠在那片结构**边缘的某个行星系**里
     * （速度太高，结构中心跳不出去 —— 见 `WarpLanding` 的类注释）。
     * 所以这里一律读 [ArrivalRecord.landing]：
     *
     * | 落点 | 窗外 | 面板"已抵达" |
     * | --- | --- | --- |
     * | 有（绝大多数） | 中心天体居中 + 行星按半长轴铺开（`SystemSkyLayout`） | 系统摘要 + 前 4 颗行星 |
     * | 没有（那片结构里没有成员） | 清空 | 只有一行"结构里没有可落的天体" |
     *
     * `GalacticSkyLayout`（团/星系成员散布）现在没有调用方：落点规则把"抵达团"变成了
     * "抵达团边缘的行星系"，团层视图不再是抵达后的第一眼。它保留为将来的**远景层**
     * （站在边缘行星系里回望星系核球），见 `docs/design/throttle-tiers-and-warp.md` §7.2。
     *
     * 同一帧连到多层时会被调用多次，**最后一次**的产物留在面板与窗外。
     *
     * @param record 抵达记录（目标 + 落点 + 抵达那一刻的停靠姿态）
     */
    /**
     * **开始停靠演出**：抵达的是一个"没有内部目标"的星系 / 星系团（`isDockingTerminal`）。
     *
     * ## 与行星系抵达的分工
     *
     * | 抵达对象 | 演出 | 谁驱动 |
     * | --- | --- | --- |
     * | 行星系 | 扑面 5 s（观测距从远点收到落点距） | [advanceArrivalApproach] |
     * | 星系 / 团 | 白闪散去 50° 全角 → 4 s 滑行 → 60° 全角，之后常驻 | 本组方法 + [DockingSweep] |
     *
     * 两者都**只写自己的那一层**：停靠演出不碰 `arrivedBodies` / 系内超巡，行星系扑面也不碰
     * `dockedStructureTarget`。混起来就会出现"停在团旁却挂着一套行星"。
     *
     * @param target 抵达的目标（团 / 星系）
     */
    private fun startStructureDockOf(target: WarpTarget) {
        if (target.kind != WarpTargetKind.GALAXY && target.kind != WarpTargetKind.GALAXY_CLUSTER) {
            return
        }
        dockedStructureTarget = target
        dockedStructureElapsedSeconds = 0f
        // 强制铺第一帧：`-1` 保证与任何合法半角都不同 ⇒ 必然重建一次
        dockedCompositionHalfAngleDeg = -1f
        structureApproachBlockedLatched = false
        // 结构尺度：角径从这个直径反算（负责人 2026-11-16 的第一性原则，见 `StructureDockScale`）
        dockedStructureDiameterLightYears =
            StructureDockScale.diameterLightYears(target.kind, target.memberCount)
        dockedStructureRadiusLightYears = dockedStructureDiameterLightYears / 2.0
        dockedRadialTravelLightYears = 0.0
        dockedCompositionCooldownSeconds = 0f
        dockedLoggedTravelPercent = -1
        dockedSweepSettledLogged = false
        applyDockedComposition(force = true)
        Log.i(
            TAG_EDITOR_HOST,
            "DOCK: 停靠在 ${target.name}（${target.kind.label}）" +
                " 起始半角=${"%.2f".format(DockingSweep.halfAngleDegAt(0f))}°" +
                " 停稳半角=${"%.2f".format(DockingSweep.finalHalfAngleDeg)}°" +
                " 时长=${"%.1f".format(DockingSweep.SECONDS)}s" +
                " 成员=${dockedMemberCountOf(target)}" +
                " 直径=${formatWarpDistance(dockedStructureDiameterLightYears)}" +
                " 停靠距=${formatWarpDistance(StructureDockScale.dockingDistanceLightYears(dockedStructureRadiusLightYears))}",
        )
        Log.i(TAG_EDITOR_HOST, "DOCK-SCALE: ${describeDockScaleOf(dockedStructureDiameterLightYears)}")
    }

    /**
     * 把"要飞多远才看得出角径变了"写成一行日志（第一性原则的取证）。
     *
     * 两个数：
     * 1. **跨过一个重建步长**所需的径向位移占结构直径的比例（`visibleTravelFraction`）；
     * 2. 按当前速度表换算的**等待时间** —— 超巡是"几亿年"，团跃迁是"零点几秒"。
     *    两者的数量级差就是"先在亚光速怎么飞都不动、到了跃迁档才看得见它在变小"的根源，
     *    不是画面里有人把距离钳住了。
     *
     * @param diameterLightYears 结构特征直径（ly）
     * @return 一行可读文本（`超巡=… · 团跃迁=…`）
     */
    private fun describeDockScaleOf(diameterLightYears: Double): String {
        val fraction = StructureDockScale.visibleTravelFraction(
            StructureDockScale.dockHalfAngleDeg,
            DOCKED_COMPOSITION_STEP_DEG.toDouble(),
        )
        val travel = fraction * diameterLightYears
        val secondsAt = { kmPerSecond: Double ->
            travel / (kmPerSecond / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR)
        }
        val supercruise = secondsAt(ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND)
        val clusterJump = secondsAt(ThrottleTier.JUMP_CLUSTER.speedBandKmPerSecond().max)
        return "直径=${formatWarpDistance(diameterLightYears)}" +
            " 跨过${"%.2f".format(DOCKED_COMPOSITION_STEP_DEG)}°需位移=${"%.2f".format(fraction * 100)}%直径" +
            "（${formatWarpDistance(travel)}）" +
            " 超巡=${formatSecondsDuration(supercruise)}" +
            " 团跃迁=${formatSecondsDuration(clusterJump)}"
    }

    /**
     * 结束停靠演出（幂等）。
     *
     * @param reason 收尾原因（只进日志：`落到行星系` / `空中退出` / `会话已离开该结构`）
     */
    private fun clearStructureDock(reason: String) {
        val target = dockedStructureTarget ?: return
        dockedStructureTarget = null
        dockedStructureElapsedSeconds = null
        dockedCompositionHalfAngleDeg = -1f
        dockedStructureRadiusLightYears = 0.0
        dockedStructureDiameterLightYears = 0.0
        dockedRadialTravelLightYears = 0.0
        dockedCompositionCooldownSeconds = 0f
        dockedLoggedTravelPercent = -1
        dockedSweepSettledLogged = false
        structureApproachBlockedLatched = false
        flight?.setStructureApproachBlocked(false)
        // 星系停靠的模型是"常驻不隐藏"的：收尾必须自己藏回去，否则它会一直挂在窗外
        warpApproachRig?.clearVisible()
        // 团停靠的构图是写进窗外那一层的：当前剖面仍是虚空档时要**重铺一次**
        // 四周散布的成员星系（`applySkyProfileOf` 在此刻会因"剖面没变"直接早退，补不上）
        val session = flight
        if (session != null && appliedSkyProfile == SkyProfile.VOID) {
            space?.showVoidGalaxies(voidGalaxiesOf(session.location))
        }
        Log.i(TAG_EDITOR_HOST, "DOCK: 结束停靠 ${target.name}（$reason）")
    }

    /**
     * 推进停靠演出一帧（`dt` 秒）。
     *
     * 星系走 [WarpApproachRig.holdDocked]（模型按角径反算距离摆到窗外），团走
     * [applyDockedComposition]（重算 4–7 片可辨星系 + 320–900 个光点 + 96 片雾）。
     *
     * @param deltaSeconds 本帧秒数；`<= 0` 时只按既有进度重画（暂停帧不推进演出）
     */
    private fun advanceStructureDock(deltaSeconds: Float) {
        if (dockedStructureTarget == null) return
        if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
            dockedStructureElapsedSeconds = (dockedStructureElapsedSeconds ?: 0f) + deltaSeconds
            dockedCompositionCooldownSeconds =
                (dockedCompositionCooldownSeconds - deltaSeconds).coerceAtLeast(0f)
            advanceDockedRadialTravel(deltaSeconds)
        }
        logDockSweepSettledOnce()
        applyDockedComposition(force = false)
    }

    /**
     * 滑行结束（4 s）时打一行几何读数：证明"构图半角现在由真实位移决定"，
     * 并且此刻的漂移确实是 0（亚光速 / 超巡下位移占直径 1e-13 量级）。
     *
     * 每次停靠只打一行：这是取证用的锚点，不是每帧状态。
     */
    private fun logDockSweepSettledOnce() {
        if (dockedSweepSettledLogged) return
        val target = dockedStructureTarget ?: return
        val elapsed = dockedStructureElapsedSeconds ?: 0f
        if (!DockingSweep.isFinished(elapsed)) return
        dockedSweepSettledLogged = true
        val diameter = dockedStructureDiameterLightYears
        val fraction = StructureDockScale.travelledFraction(dockedRadialTravelLightYears, diameter)
        Log.i(
            TAG_EDITOR_HOST,
            "DOCK-SCALE: 滑行结束 ${target.name} 半角=${"%.2f".format(dockedHalfAngleDeg())}°" +
                " 径向位移=${formatWarpDistance(Math.abs(dockedRadialTravelLightYears))}" +
                "（占直径 ${"%.2e".format(fraction)}）" +
                " 角径漂移=${"%.2e".format(dockedGeometricDriftDeg())}°",
        )
    }

    /**
     * 本帧的**角径漂移**（度）= 几何半角 − 停靠半角；正 = 靠近变大，负 = 远离变小。
     *
     * 只在日志里用（[dockedHalfAngleDeg] 内部是同一份算式）。
     */
    private fun dockedGeometricDriftDeg(): Double {
        val radius = dockedStructureRadiusLightYears
        if (radius <= 0.0) return 0.0
        val distance = StructureDockScale.dockingDistanceLightYears(radius) - dockedRadialTravelLightYears
        return StructureDockScale.halfAngleDegrees(radius, distance) -
            StructureDockScale.dockHalfAngleDeg
    }

    /**
     * 构图**因几何变化**而重建时打一行（每 1% 直径最多一行）。
     *
     * 滑行期间的重建不打（那是表演曲线，不是位移），所以这一行出现就说明
     * "飞船真的飞出了能改变角径的距离"。
     *
     * @param target 停靠的结构
     * @param previousHalfAngleDeg 上一次交给窗外的半角（度）
     * @param halfAngleDeg 本次的半角（度）
     */
    private fun logDockGeometryIfVisible(
        target: WarpTarget,
        previousHalfAngleDeg: Float,
        halfAngleDeg: Float,
    ) {
        if (!DockingSweep.isFinished(dockedStructureElapsedSeconds ?: 0f)) return
        val diameter = dockedStructureDiameterLightYears
        val fraction = StructureDockScale.travelledFraction(dockedRadialTravelLightYears, diameter)
        val percent = (fraction * 100.0).toInt()
        if (percent == dockedLoggedTravelPercent) return
        dockedLoggedTravelPercent = percent
        val distance =
            StructureDockScale.dockingDistanceLightYears(dockedStructureRadiusLightYears) -
                dockedRadialTravelLightYears
        Log.i(
            TAG_EDITOR_HOST,
            "DOCK-SCALE: ${target.name} 角径 ${"%.2f".format(previousHalfAngleDeg)}°" +
                " → ${"%.2f".format(halfAngleDeg)}°" +
                " 径向${if (dockedRadialTravelLightYears < 0.0) "远离" else "靠近"}=" +
                formatWarpDistance(Math.abs(dockedRadialTravelLightYears)) +
                "（占直径 ${"%.1f".format(fraction * 100.0)}%）" +
                " 观测距=${formatWarpDistance(distance)}",
        )
    }

    /**
     * 累加**沿径向**的位移（`速度 · 指向结构的方向 × dt`，正 = 靠近）。
     *
     * ## 为什么只取径向
     *
     * 角径只由"到结构中心的距离"决定。把横向平移也算进来，绕着结构飞一圈会被当成
     * "先远离再靠近"，角径就会无缘无故地缩一下再涨回来。
     *
     * ## 为什么用速度积分而不是读 `positionMeters`
     *
     * 见 [dockedRadialTravelLightYears] 的注释：天球坐标的累计位移在跃迁档是 1e26 m 的
     * `Float`，两次相减只剩量化误差；停靠期间每帧只走几 km 到几百 ly，必须自己累加。
     *
     * 速度取自 [FlightState]（船体局部分解换成天球三轴），量级从 200 km/s 到 1e20 km/s
     * 都属于"读出来是多少就是多少"——`Double` 分量让这一步不会溢出。
     *
     * @param deltaSeconds 本帧秒数（调用方保证 > 0 且有限）
     */
    private fun advanceDockedRadialTravel(deltaSeconds: Float) {
        val target = dockedStructureTarget ?: return
        val state = flight?.state?.value ?: return
        val toStructure = target.direction.normalized()
        val velocity = state.velocity
        // 三个方向都在**天球**系（与 `WarpTarget.direction` 同系），所以能直接点积
        val radialKmPerSecond =
            velocity.forwardKmPerSecond * Vec3.dot(state.headingDirection(), toStructure).toDouble() +
                velocity.strafeRightKmPerSecond * Vec3.dot(state.rightDirection(), toStructure).toDouble() +
                velocity.strafeUpKmPerSecond * Vec3.dot(state.upDirection(), toStructure).toDouble()
        dockedRadialTravelLightYears +=
            radialKmPerSecond * deltaSeconds / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
    }

    /**
     * 本帧构图该占的**半角**（度）= 刹车滑行曲线 + 真实径向位移带来的角径漂移。
     *
     * ## 两段的分工
     *
     * - [DockingSweep] 给 25° → 30° 的 4 s 滑行（表演，"刹车余量"）；
     * - 几何给"从停靠距离起，沿径向飞了多远"造成的角径变化
     *   （`atan(R / (d₀ + 位移)) − 30°`）。
     *
     * 前者是**设定**，后者是**事实**；两者相加而不是二选一，滑行中途加速也不会跳变。
     *
     * ## 为什么看起来"钉住"了
     *
     * 亚光速 / 超巡的径向位移在结构直径面前是 1e-17～1e-13 量级，角径漂移远小于
     * 重建步长（0.25°），于是构图不重建 —— 这就是负责人说的"观测距截断"，它是
     * [StructureDockScale] 那条几何判据的结论，不是这里写死的钳制。
     */
    private fun dockedHalfAngleDeg(): Float {
        val sweepHalfAngleDeg = DockingSweep.halfAngleDegAt(dockedStructureElapsedSeconds ?: 0f)
        val radius = dockedStructureRadiusLightYears
        if (radius <= 0.0) return sweepHalfAngleDeg
        val dockingDistance = StructureDockScale.dockingDistanceLightYears(radius)
        // 正位移 = 靠近 ⇒ 距离变小
        val distance = dockingDistance - dockedRadialTravelLightYears
        val geometric = StructureDockScale.halfAngleDegrees(radius, distance)
        val drift = geometric - StructureDockScale.dockHalfAngleDeg
        return StructureDockScale.clampHalfAngleDeg(sweepHalfAngleDeg + drift).toFloat()
    }

    /**
     * 把当前半角下的停靠构图交给窗外。
     *
     * ## 为什么按角径步长节流（不是每帧）
     *
     * `PortholeSpace.showVoidGalaxies` 会重建整个 mesh（团最多约 1000 片：
     * 4–7 片可辨星系 + 320–900 个光点 + 96 片雾）。
     * 每帧重建正是 BUG-0104 的形状（实测 9.6 次/秒重建一张贴片就掉帧）。4 s 里
     * 从 25° 到 30° 只需 20 次重建（[DOCKED_COMPOSITION_STEP_DEG] = 0.25°），
     * 60 fps 下平均 12 帧一次，肉眼连续。
     *
     * 星系分支不重建任何东西：`holdDocked` 只改实体变换（距离由角径反算）。
     *
     * @param force `true` = 无视节流立刻画一次（抵达当帧、剖面刚换过）
     */
    private fun applyDockedComposition(force: Boolean) {
        val target = dockedStructureTarget ?: return
        val halfAngleDeg = dockedHalfAngleDeg()
        when (target.kind) {
            WarpTargetKind.GALAXY_CLUSTER -> {
                if (!force) {
                    if (Math.abs(halfAngleDeg - dockedCompositionHalfAngleDeg) <
                        DOCKED_COMPOSITION_STEP_DEG
                    ) {
                        return
                    }
                    // 冷却只在滑行**结束之后**生效：4 s 滑行本身就要 20 次重建（每次 0.25°），
                    // 压冷却会把"刹车滑行"压成几段跳变，那正是负责人验收过的观感
                    if (DockingSweep.isFinished(dockedStructureElapsedSeconds ?: 0f) &&
                        dockedCompositionCooldownSeconds > 0f
                    ) {
                        return
                    }
                }
                val previousHalfAngleDeg = dockedCompositionHalfAngleDeg
                space?.showVoidGalaxies(dockCompositionOf(target, halfAngleDeg))
                dockedCompositionHalfAngleDeg = halfAngleDeg
                dockedCompositionCooldownSeconds = DOCKED_COMPOSITION_COOLDOWN_SECONDS
                logDockGeometryIfVisible(target, previousHalfAngleDeg, halfAngleDeg)
            }
            WarpTargetKind.GALAXY -> {
                val viewer = currentViewerPose()
                // `WarpTarget.direction` 是**天球**坐标（与 `headingDirection()` 同系），
                // 而模型要摆在 Stage 里。换算只有一条路：天球 → Stage 的旋转就是
                // `state.skyRotation`（`SkyFlightRig.skyRotation` 的同一个量），
                // 收敛在 `WarpModelPlacement.approachStageDirection` 一处。
                // 不换算的话，玩家一转船头天球在转、模型却钉在原处，停靠的星系会从窗外"跑掉"
                val stageDirection =
                    WarpModelPlacement.approachStageDirection(
                        skyDirection = target.direction,
                        skyToStage = flight?.state?.value?.skyRotation ?: FlightQuat.IDENTITY,
                    )
                val held =
                    ensureWarpApproachRig()?.holdDocked(
                        galaxyId = target.id,
                        halfAngleDeg = halfAngleDeg,
                        eyeM = viewer.eyeM.toVector3(),
                        gazeForwardM = stageDirection.toVector3(),
                    ) == true
                // 建件失败 / 还没烘好：模型这一帧画不出来，但演出的时钟继续走。
                // 只记一次（`dockedCompositionHalfAngleDeg == -1`），否则每帧一行会把日志冲干净
                if (!held && dockedCompositionHalfAngleDeg < 0f) {
                    Log.i(
                        TAG_EDITOR_HOST,
                        "DOCK: 星系模型未就绪（${target.id}），继续等烘焙；窗外先只有天球",
                    )
                }
                dockedCompositionHalfAngleDeg = halfAngleDeg
            }
            else -> Unit
        }
    }

    /**
     * 团停靠构图（核心光点 + 成员贴图 + 体积雾），与 `voidGalaxiesOf` 共用同一份数据来源。
     *
     * @param target 团目标
     * @param envelopeHalfAngleDeg 包络半角（度）
     */
    private fun dockCompositionOf(
        target: WarpTarget,
        envelopeHalfAngleDeg: Float,
    ): List<VoidGalaxy> {
        val memberCount = dockedMemberCountOf(target)
        return ClusterDockLayout.galaxiesOf(target, memberCount, envelopeHalfAngleDeg) +
            ClusterDockLayout.fogPuffsOf(target, memberCount, envelopeHalfAngleDeg)
    }

    /**
     * 停靠构图要用的**成员星系数**。
     *
     * 优先取星表值（`WarpTarget.memberCount`，来自 Cosmicflows 的 `Ngal`）：它才是
     * "这个群里有多少星系"，与目标表里有没有子目标无关。旧实现用
     * `childrenOf(id).size`，而关闭虚拟天体时群**没有子目标** ⇒ 恒为 0 ⇒
     * 富团也只画下限档（320 光点、最淡的雾），实拍看起来所有团一样稀。
     *
     * 落回子目标数只覆盖"没有星表成员数"的那两类：程序化星系团（`cluster:<名>`，
     * 成员是现场生成的）与星图上不存在的 id。
     *
     * @param target 团目标
     * @return 成员星系数（≥ 0；0 = 既没有星表值也没有子目标）
     */
    private fun dockedMemberCountOf(target: WarpTarget): Int =
        target.memberCount ?: (warpTargeting?.childrenOf(target.id)?.size ?: 0)

    /**
     * 取（必要时新建）跃迁逼近/停靠模型装配。
     *
     * 停靠星系可能**没有经历过逼近表演**（倒计时窗口里直接拉杆捕获、调试摆位），
     * 那时 `warpApproachRig` 还是 `null` —— 停靠演出必须自己把它建起来，
     * 否则"停在一颗星系旁却什么都没有"。
     *
     * @return 装配；`content` 还没就绪时返回 `null`（下一帧再试）
     */
    private fun ensureWarpApproachRig(): WarpApproachRig? {
        warpApproachRig?.let { return it }
        val content = this.content ?: return null
        return WarpApproachRig(content, universeWorld = { space?.universeWorldRoot }, useShaderDisk = galaxyDiskUsesShader).also {
            warpApproachRig = it
        }
    }

    /**
     * 会话里"正在停靠的那座结构"对应的目标；`null` = 没有停靠结构。
     *
     * 单一所有者是 [FlightSession.dockedStructureId]（"我在哪"的真相），
     * 这里只负责把 id 换成目标对象：先看演出抄下来的那一份（抵达当帧就在），
     * 再落回目标表（直接摆位过去时没有演出，表里仍然查得到）。
     *
     * 产出的目标有三处消费者，且都必须是**同一份**：挡路闸门（判角距）、
     * HUD 行 ①（报星表距离）、`DOCK:` 日志（报成员数）。
     *
     * @param session 飞行会话
     * @return 团 / 星系目标；`null` = 没停靠或目标表里查不到
     */
    private fun dockedStructureTargetOf(session: FlightSession): WarpTarget? {
        val dockedId = session.dockedStructureId ?: return null
        return dockedStructureTarget?.takeIf { it.id == dockedId }
            ?: warpTargeting?.targetById(dockedId)
    }

    /**
     * **挡路闸门**：停在结构旁、船头仍对着它、且没锁目标 ⇒ 不许升跃迁档。
     *
     * 判据在 [StructureApproachGate]（纯函数 + 回滞），这里只负责三件事：
     * 1. 会话说"没有停靠结构"就收尾演出（单一所有者：**会话**才是"我在哪"的真相）；
     * 2. 把本帧判据写进会话（[FlightSession.setStructureApproachBlocked]）；
     * 3. 状态翻转时打一行日志（玩家看不到就被挡，只能靠日志取证）。
     *
     * @param session 飞行会话
     */
    private fun advanceStructureApproachGate(session: FlightSession) {
        val dockedId = session.dockedStructureId
        if (dockedId == null) {
            clearStructureDock("会话已离开该结构")
            session.setStructureApproachBlocked(false)
            return
        }
        // 演出用的那份是抵达时抄的；会话里换了结构（例如直接摆位过去）时以目标表为准
        val target = dockedStructureTargetOf(session)
        if (target == null) {
            // 目标表里查不到（星表缺失 / 调试注入）：没有方向就没法判角距，放行并记一行
            if (dockedStructureTarget != null) {
                Log.w(TAG_EDITOR_HOST, "DOCK: 停靠结构 $dockedId 不在目标表里，挡路闸门放行")
                clearStructureDock("目标表里查不到")
            }
            session.setStructureApproachBlocked(false)
            return
        }
        val blocked =
            StructureApproachGate.blocks(
                headingDirection = session.state.value.headingDirection(),
                structureDirection = target.direction,
                latched = structureApproachBlockedLatched,
                hasLockedTarget = session.warpTarget() != null,
            )
        val changed = blocked != structureApproachBlockedLatched
        structureApproachBlockedLatched = blocked
        session.setStructureApproachBlocked(blocked)
        if (changed) {
            Log.i(
                TAG_EDITOR_HOST,
                if (blocked) {
                    "DOCK-GATE: 停靠结构挡路（${target.name}），无目标跃迁已封" +
                        "（锥全角=${"%.0f".format(StructureApproachGate.CONE_FULL_ANGLE_DEG)}°）" +
                        "：${StructureApproachGate.BLOCKED_NOTE}"
                } else {
                    "DOCK-GATE: 已离开结构方向（${target.name}），无目标跃迁恢复"
                },
            )
        }
    }

    private fun showArrivalOf(record: ArrivalRecord) {
        val target = record.target
        val landing = record.landing
        // 全流程证据：到站判定的那一次（抵达到哪一层、有没有落点）
        flowStage(
            FlowStage.WARP_ARRIVE,
            "OK",
            "目标=${target.name} 层级=${target.kind.label}" +
                " 落点=${landing?.system?.name ?: "无（停在结构本身）"}",
        )
        // 有落点就显示落到的行星系；没有落点说明那片结构里没有成员（星表缺失），无从取落点
        val systemTarget = landing?.system ?: target
        val system = ProceduralUniverse.planetarySystemOf(systemTarget)
        if (system == null) {
            flowStage(
                FlowStage.ARRIVAL_BODIES,
                "NO_SYSTEM",
                "结构=${target.name}（没有成员，停在结构本身）",
            )
            arrivedSystem = null
            arrivalHeadline =
                "已抵达 ${target.name} · 观测 ${formatWarpDistance(target.distanceLightYears)}" +
                    " · 结构里没有可落的天体"
            arrivedBodies = emptyList()
            flight?.setSystemBodies(emptyList())
            space?.clearSkyBodies()
            // 没有可落的天体 = 终点就是那个结构本身：开始 60° 停靠演出（§7.1 第 5b 步）。
            // 只有星系 / 团会走到这里（行星系一定有生成器给的天体）
            startStructureDockOf(target)
            Log.i(TAG_EDITOR_HOST, "ARRIVAL: 抵达 ${target.name}（${target.kind.label}）没有成员，停在结构本身")
            return
        }
        // 落到行星系：上一处"停靠结构"作废（窗外那团靠近景必须撤掉）
        clearStructureDock("落到行星系 ${system.id}")
        // 船头对着的是**落点中心天体**的方向（不是锁定目标的方向）
        val centerDirection = landing?.centerDirection ?: target.direction
        // 抵达距离按恒星半径反算（固定 0.05–0.3 AU 会让红矮星过小、红超巨星落到星体内部）。
        // 这个值同时用于窗外角径、星体锁定候选与 HUD 的"落点距"，三处必须是同一个数。
        val observerDistanceAu = SystemSkyLayout.arrivalDistanceAu(system)
        // ---- 扑面起点：看得见整个行星系的那个距离 ----
        //
        // 口径（负责人 2026-11-15）：「整个行星系都画好，然后行星系铺面而来」。
        // 所以抵达当帧画的是**远点**：中心天体 + 行星 + 轨道线全都用同一份物理船位
        // `ArrivalApproach.cruiseAt(farAu)`，之后 5 s 里观测距一路收到落点距。
        // 三样东西同源 ⇒ 恒星永远在环心，行星永远连在自己的轨道线上。
        val farAu = ArrivalApproach.farDistanceAu(system, observerDistanceAu)
        val approachCruise = ArrivalApproach.cruiseAt(farAu)
        val bodies = SystemSkyFromCruise.bodiesOf(system, approachCruise, centerDirection)
        if (bodies.isEmpty()) {
            // 理论上不会发生（生成器下限保证至少 1 个），留下日志而不是静默画空网格
            arrivedSystem = null
            arrivalHeadline = null
            arrivedBodies = emptyList()
            flight?.setSystemBodies(emptyList())
            space?.clearSkyBodies()
            flowStage(
                FlowStage.ARRIVAL_BODIES,
                "NO_BODIES",
                "行星系=${systemTarget.name}（没有可画的天体）",
            )
            Log.w(TAG_EDITOR_HOST, "ARRIVAL: 落点系统 ${systemTarget.name} 没有可画的天体")
            return
        }
        arrivedSystem = system
        // 星体锁定的候选表跟着抵达一起换：先用**扑面起点**那份（与窗外逐位相同），
        // 扑面结束后 [advanceArrivalApproach] 会用终态那份刷新一次。
        flight?.setSystemBodies(systemBodyTargetsOf(system, bodies, farAu))
        // 真正到站 = 这一套天体确实装好了。预加载那条路径已经写过同一个 id，
        // 这里再写一次是为了覆盖"没有预加载、直接到站"（测试钻取 / 帧太长）的情况
        preloadedSystemId = system.id
        arrivalHeadline = landingHeadlineOf(record, system)
        arrivedBodies = bodies
        space?.clearWarpExitBeacon()
        space?.showSkyBodies(bodies)
        space?.setCenterBodyVisible(true)
        // 扑面由 [advanceArrivalApproach] 全权驱动（观测距收缩），
        // **不再**调 `startStarArrivalApproach()` —— 那条只动中心天体一颗真球，
        // 行星与轨道线会留在终态，三套排布对不上。
        arrivalApproachFarAu = farAu
        arrivalApproachNearAu = observerDistanceAu
        // ---- 抵达帧一次定档（BUG-0208 方案 A+；2026-11-30 扩到会跨档的伴星）----
        //
        // 白闪正满盖这一帧（`flashCover = 1`）把名单定死：中心天体恒钉（按扑面终点角径），
        // 伴星只在"起点档 ≠ 终点档"时钉（见 `ArrivalPinPlanner`）。
        // 不能按本帧角径：这一帧天体摆在远点（恒星半角约 0.05°），按本帧分类只会得到光点 / 光斑，
        // 于是整段扑面里它们被拉大成纸板，到扑面结束才突然换成真球 —— 那正是"换脸"。
        // 终点角径取 `cruiseAt(observerDistanceAu)` 那一份，与 `advanceArrivalApproach` 在
        // `progress = 1` 时重建的 `finalBodies` 是**同一表达式**，定档值与终态分类不会打架。
        val startHalfAngles =
            bodies.associate {
                renderTargetIdOf(it) to it.effectivePhysicalHalfAngleDegrees.toDouble()
            }
        val endBodies =
            SystemSkyFromCruise.bodiesOf(
                system,
                ArrivalApproach.cruiseAt(observerDistanceAu),
                centerDirection,
            )
        // 终态角色：用**同一套分类器**在终点排布上算一遍。定档值必须与终态分类一致，
        // 否则解档那一帧会硬切（实测 `chart:group/186/g0/s1` 的伴星 `b` 终态在视野外，
        // 被钉成低模后解档立刻 `低模→光斑`）。`navTargetId = null`：抵达帧的导航目标是
        // 行星系本身、不在候选表里，分类会自然走到"视野内角径最大者 = SALIENT"那一支。
        val endRoles =
            RenderTargetClassifier.classify(
                candidates =
                    endBodies.map { body ->
                        RenderCandidate(
                            id = renderTargetIdOf(body),
                            direction =
                                DoubleVec3(
                                    body.direction.x.toDouble(),
                                    body.direction.y.toDouble(),
                                    body.direction.z.toDouble(),
                                ),
                            physicalHalfAngleDegrees =
                                body.effectivePhysicalHalfAngleDegrees.toDouble(),
                            displayHalfAngleDegrees = body.halfAngleDegrees.toDouble(),
                            kind = renderBodyKindOf(body.kind, body.discSkin),
                        )
                    },
                forward =
                    DoubleVec3(
                        centerDirection.x.toDouble(),
                        centerDirection.y.toDouble(),
                        centerDirection.z.toDouble(),
                    ),
                navTargetId = null,
                prefetchWindowSeconds = 0.0,
            )
        val pinPlan =
            ArrivalPinPlanner.plan(
                endBodies.mapIndexed { index, body ->
                    val id = renderTargetIdOf(body)
                    ArrivalBodyAngles(
                        id = id,
                        startHalfAngleDeg = startHalfAngles[id] ?: Double.NaN,
                        endHalfAngleDeg = body.effectivePhysicalHalfAngleDegrees.toDouble(),
                        kind = renderBodyKindOf(body.kind, body.discSkin),
                        role = endRoles.roleOf(id),
                        isCenter = index == 0,
                    )
                },
            )
        renderTierPump.pinArrivalTargets(
            requests = pinPlan.requests,
            nowSeconds = System.nanoTime() * NANOS_TO_SECONDS,
            durationSeconds = ArrivalApproach.APPROACH_SECONDS,
            skippedCount = pinPlan.skipped,
        )
        arrivalApproachElapsedSeconds = 0f
        arrivalApproachRingStep = -1
        // 系内超巡船位：**语义**上已经在落点（HUD / 引力井 / 锁定都用这个数），
        // 扑面只是渲染侧的观测距在收 —— 两者不要混成一个量。
        val ship = SystemCruiseState.dockedAt(observerDistanceAu)
        systemCruise = ship
        cruiseStarDirection = centerDirection
        cruiseSystem = system
        cruiseArrivalDistanceAu = observerDistanceAu
        orbitRingRefresh.reset()
        surfaceContactLatched = false
        refreshOrbitRings(
            system = system,
            cruise = approachCruise,
            starStageDirection = centerDirection,
            lockedPlanetName = null,
            force = true,
        )
        Log.i(
            TAG_EDITOR_HOST,
            "ARRIVAL: ${record.target.name}（${record.target.kind.label}）→ 落入 ${system.id} " +
                "${system.summary()} 天体=${bodies.size} " +
                "落点距=${"%.3f".format(observerDistanceAu)}AU " +
                "扑面起=${"%.3f".format(farAu)}AU→${"%.3f".format(observerDistanceAu)}AU " +
                "${"%.1f".format(ArrivalApproach.APPROACH_SECONDS)}s " +
                "雪线=${"%.2f".format(system.snowLineAu)}AU " +
                "宜居带=${"%.2f".format(system.habitableZoneAu.start)}–${"%.2f".format(system.habitableZoneAu.endInclusive)}AU",
        )
        // 全流程证据：天体已挂上窗外 + 扑面开始（这两件事决定了"抵达后看不看得见东西"）
        flowStage(
            FlowStage.ARRIVAL_BODIES,
            "OK",
            "行星系=${system.id} 天体=${bodies.size} 落点距=${"%.4f".format(observerDistanceAu)}AU",
        )
        flowStage(
            FlowStage.ARRIVAL_APPROACH,
            "BEGIN",
            "起=${"%.4f".format(farAu)}AU 终=${"%.4f".format(observerDistanceAu)}AU" +
                " 时长=${"%.1f".format(ArrivalApproach.APPROACH_SECONDS)}s",
        )
        logDock(record, system, bodies.first(), observerDistanceAu)
    }

    /**
     * 抵达面板的一行摘要。
     *
     * 落点与锁定目标不是同一层时必须说明"从哪个结构被捕获"，否则玩家会以为
     * "我明明跃迁到星系团，怎么停在某个恒星系里"。同一层（直接跃迁到行星系）时
     * 只用系统摘要，不多加一句。
     *
     * @param record 抵达记录
     * @param system 落到的行星系
     */
    private fun landingHeadlineOf(record: ArrivalRecord, system: PlanetarySystem): String {
        val structure = record.landing?.capturedBy
        return if (structure == null) {
            system.summary()
        } else {
            "${system.summary()} · ${structure.name} 边缘捕获"
        }
    }

    /**
     * 记一行**停靠证据**：到站后船是停住的、船头正对落点中心天体。
     *
     * ## 为什么要专门记这一行
     *
     * "停在中心天体旁"这条要求有四个可量的面（速度 / 朝向 / 落点距 / 中心天体视径），
     * 但它们分散在飞行状态与布局约定里，日志里只能看见生成结果（`ARRIVAL`）。
     * 之前验证"停靠"只能靠读单测断言，模拟器上跑完看不出到底停没停。
     *
     * 判据：速度应为 0（[FlightSession.dockAtTarget] 把三轴速度与角速度全部归零），
     * 船头与中心天体方向的余弦应为 1。任何一项不为 0/1 都说明停靠没有真正落地。
     *
     * ⚠️ `state` 必须是**抵达那一刻**的（来自 [ArrivalRecord.dockedState]），
     * 不能用帧末的 `session.state.value`：油门没松时后续子步会重新加速，
     * 实测帧末读到过 2.1 亿 km/s，与"停住"完全相反。
     *
     * @param record 抵达记录（取停靠姿态与落点）
     * @param system 落到的行星系（生成结果）
     * @param center 天体列表第一项（中心天体），读它的显示半角
     * @param observerDistanceAu 实际抵达距离（AU）。**不能**从 `record.landing` 取：
     *   那里的 0.05–0.3 AU 与恒星大小无关，与窗外角径对不上
     */
    private fun logDock(
        record: ArrivalRecord,
        system: PlanetarySystem,
        center: SkyBody,
        observerDistanceAu: Double,
    ) {
        val state: FlightState = record.dockedState
        val centerDirection = record.landing?.centerDirection ?: record.target.direction
        val heading = state.headingDirection()
        val cosine = Vec3.dot(heading.normalized(), centerDirection.normalized())
        val offsetDegrees = Math.toDegrees(kotlin.math.acos(cosine.coerceIn(-1f, 1f).toDouble())).toFloat()
        Log.i(
            TAG_EDITOR_HOST,
            "DOCK: 停靠 ${system.id} 速度=${"%.4f".format(state.velocity.magnitude())}km/s" +
                " 角速度=${"%.4f".format(kotlin.math.abs(state.yawRateRadPerSecond) + kotlin.math.abs(state.pitchRateRadPerSecond) + kotlin.math.abs(state.rollRateRadPerSecond))}rad/s" +
                " 船头余弦=${"%.5f".format(cosine)} 偏离=${"%.3f".format(offsetDegrees)}°" +
                " 中心=${system.centerLabel} 落点距=${"%.4f".format(observerDistanceAu)}AU" +
                " 中心视半角=${"%.2f".format(center.halfAngleDegrees)}°" +
                " 最外侧轨道=${"%.2f".format(system.planets.maxOfOrNull { it.semiMajorAxisAu } ?: 0.0)}AU",
        )
    }

    /**
     * 判定本帧是否发生了需要抖动的**事件**，并推进抖动波形。
     *
     * ## 两类事件的判定来源不同
     *
     * | 事件 | 判定依据 | 为什么 |
     * | --- | --- | --- |
     * | 引擎启停（`CA`） | 前进速度跨越 [START_STOP_SPEED_THRESHOLD_KM_PER_SECOND] | 这是"有没有在动"的边沿 |
     * | 升 / 降档（`BD`） | 会话产出了新的 [TierTransition] | 档位是状态机的输出，不该在这里重算 |
     *
     * ## 为什么用"上一个迁移对象"去重
     *
     * `lastTierTransition()` 会一直保留到下一次迁移，所以**不能**只看它非空就触发，
     * 否则整个档位期间每帧都会重新起振（抖动永远停不下来）。
     *
     * @param deltaSeconds 本帧秒数
     * @param session 飞行会话（只读：取档位迁移与速度）
     * @param state 本帧状态（取前进速度）
     */
    private fun updateShake(deltaSeconds: Float, session: FlightSession, state: FlightState) {
        val speed = state.velocity.forwardKmPerSecond
        val transition = session.lastTierTransition()
        if (deltaSeconds > 0f) {
            if (pendingArrivalShake) {
                // 退出跃迁优先于同帧的档位切换：抵达会强制落回超巡，那一跳是**结果**不是原因，
                // 让 `BD` 覆盖掉 `AC` 的话玩家看到的就不是"退出跃迁的减速抖动"了
                triggerShake(ShakeModel.Presets.WARP_EXIT, reason = "退出跃迁抵达")
            } else if (isStartStopCrossing(previousForwardSpeedKmPerSecond, speed)) {
                triggerShake(ShakeModel.Presets.START_STOP, reason = "引擎启停")
            } else if (transition != null && transition != lastShakenTransition) {
                triggerShake(ShakeModel.Presets.TIER_SHIFT, reason = "档位切换 ${transition.from.titleZh}→${transition.to.titleZh}")
                // TRACE-PROBE(P05) 跃迁速度换挡：这是"换挡多少次"的计数点（只在真正迁移时进）。
                FlightTrace.event(TraceChannel.TIER, TraceCounters.TIER_SHIFT) {
                    "换挡 ${transition.from.titleEn} → ${transition.to.titleEn}" +
                        "（${transition.from.titleZh}→${transition.to.titleZh}）" +
                        " 原因=${transition.reason.name} 需充能=${transition.requiresCharge}" +
                        " 迁移速度=%.3e km/s".format(Locale.US, transition.speedAtShiftKmPerSecond) +
                        " 目标=${session.warpTarget()?.name ?: "无"}"
                }
            }
            pendingArrivalShake = false
            previousForwardSpeedKmPerSecond = speed
        }
        lastShakenTransition = transition
        cockpitShake.advance(deltaSeconds)
    }

    /**
     * 触发一段抖动并打一行日志。
     *
     * 日志是**唯一**能验证抖动的证据：模拟器 Stage 的帧循环在头姿静止时只有约 1 Hz
     * （KB C31），2 s 的抖动只落到两帧上，肉眼与截图都看不出波形。
     *
     * @param profile 抖动配置
     * @param reason 触发原因（日志可读性）
     */
    private fun triggerShake(profile: ShakeModel.Profile, reason: String) {
        cockpitShake.trigger(profile)
        Log.i(
            TAG_EDITOR_HOST,
            "SHAKE: 触发 $reason 幅频=${profile.code} " +
                "幅度=${profile.peakAmplitudeDegrees}° 频率=${profile.frequencyHz}Hz " +
                "时长=${profile.durationSeconds}s",
        )
    }

    /**
     * 调试：每 [HMD_TRACKING_LOG_INTERVAL_S] 秒打一行头姿（位置 + 前向）。
     *
     * 为什么需要：`HMDPose` 到底是"跟着模拟器的视角动"还是"恒为零值 + 单位四元数"，
     * 决定"把物体摆到玩家眼前"能不能在模拟器里验收（KB C34 只测了静止值）。
     * 打开后在模拟器窗口里拖动鼠标转视角，看这一行的 forward 是否跟着变即可。
     *
     * @param deltaSeconds 本帧时长（秒），只用来累加节流计时
     */
    private fun logHmdTracking(deltaSeconds: Float) {
        val source =
            headPose
                ?: HmdPoseSource().also {
                    it.start()
                    headPose = it
                }
        hmdLogElapsedSeconds += deltaSeconds
        if (hmdLogElapsedSeconds < HMD_TRACKING_LOG_INTERVAL_S) return
        hmdLogElapsedSeconds = 0f
        val pose = source.current()
        if (pose == null) {
            Log.i(TAG_EDITOR_HOST, "HMD-TRACK: 没有头姿（未启动或首帧未到）")
            return
        }
        Log.i(
            TAG_EDITOR_HOST,
            "HMD-TRACK: pos=${pose.positionM.describe()} forward=${pose.forward.describe()}",
        )
    }

    /**
     * 调试：每 0.5 s 打一行操作面输入。
     *
     * 只读 [FlightSession] 的输入快照与状态，不产生任何行为。用来在模拟器里验证
     * "拖到某个位置 ⇒ 对应轴取到某个值"，这是轮盘与滑块唯一可量化的验收方式。
     *
     * @param session 驾驶会话
     * @param state 本帧状态
     * @param deltaSeconds 本帧时长
     */
    private fun logFlightInput(session: FlightSession, state: FlightState, deltaSeconds: Float) {
        inputLogElapsedSeconds += deltaSeconds
        val input = session.inputSnapshot()
        val lever = session.throttleLever()
        val changed =
            inputAxisMaxDelta(input, lastLoggedInput) > INPUT_LOG_CHANGE_THRESHOLD ||
                // 推力杆不在这份快照里（它决定"目标速度"而不是轴值），单独判一次：
                // 否则拖杆时只有 0.5 s 心跳，抓不到拖拽过程
                kotlin.math.abs(lever - (lastLoggedLever ?: lever)) > INPUT_LOG_CHANGE_THRESHOLD
        // 两种触发：心跳（0.5 s 一次，证明"没动"也是稳定值）与边沿（轴值跳变 > 0.05，
        // 抓住拖拽过程中的中间值）。只靠心跳会漏掉快速拖拽的峰值，只靠边沿又看不出"静止"。
        if (!changed && inputLogElapsedSeconds < INPUT_LOG_INTERVAL_SECONDS) return
        inputLogElapsedSeconds = 0f
        lastLoggedInput = input
        lastLoggedLever = lever
        // 用 `formatFixed` 逐个格式化，而不是对整串调 `String.format`：
        // Kotlin 里 `"a" + "b" + "c".format(x)` 只会格式化最后一个字面量，
        // 前面几段的占位符会原样打出来（这条日志曾经就是这么错的）。
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-INPUT: 档位=${session.tier().titleEn}" +
                " 杆位=${formatFixed(session.throttleLever())}" +
                " 偏航=${formatFixed(input.yaw)}" +
                " 俯仰=${formatFixed(input.pitch)}" +
                " 翻滚=${formatFixed(input.roll)}" +
                " 平移=${formatFixed(input.strafeRight)}/${formatFixed(input.strafeUp)}" +
                " 前后=${formatFixed(input.longitudinal)}" +
                " 速度=${formatFixed(state.velocity.magnitude())} km/s",
        )
    }

    /**
     * 调试：档位**迁移那一次**打一行（不是每帧）。
     *
     * M2 的验收只看这一行：从哪个档到哪个档、什么原因、判定时那一刻的实际速度。
     * 心跳式的档位日志在跃迁档里会淹掉自己，所以只在 `lastLoggedTier` 变化时打。
     *
     * @param session 驾驶会话
     */
    private fun logTierTransition(session: FlightSession) {
        // 满杆想进跃迁档但没有目标：**每轮推杆只报一次**。
        //
        // `TierController` 被拒后会把按住时长清零，1.8 s 后重新试一次 —— 所以这个读数
        // 是"1.8 s 一次的真"，不是每帧。按帧打日志等于站着不动 20 行/分钟（BUG-0128 同型）。
        // 复位条件用"目标出现"或"杆离开越界区"：那是这一轮推杆真正结束的时刻。
        val stillPushing = ThrottleLever.isOverdrive(session.throttleLever())
        if (session.warp.hasTarget || !stillPushing) reportedNoTargetUpshift = false
        if (session.upshiftRejectedForNoTarget && !reportedNoTargetUpshift) {
            reportedNoTargetUpshift = true
            Log.i(
                TAG_EDITOR_HOST,
                "FLIGHT-TIER: 升档被拒（无跃迁目标）" +
                    " 杆位=${formatFixed(session.throttleLever())}" +
                    " 档位=${session.tier().name}" +
                    " 说明=船头 ${"%.0f".format(WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES)}° 内没有可捕获目标，" +
                    "按当前档位直线飞行；转到目标锥内会自动补锁",
            )
        }
        val tier = session.tier()
        val previous = lastLoggedTier
        lastLoggedTier = tier
        if (previous == null || previous == tier) return
        val transition = session.lastTierTransition()
        // 没有迁移对象 = 这次换档是"强制落点"（抵达 / 取消跃迁），不是状态机判出来的。
        // 那种情况下不能打印上一次的 原因 / 判定速度：它们属于另一次迁移。
        val detail =
            if (transition == null) {
                " 原因=强制"
            } else {
                " 原因=${transition.reason}" +
                    " 需充能=${transition.requiresCharge}" +
                    // 用迁移**判定时**的速度，不用帧末值：升档后速度会立刻朝新档目标冲，
                    // 帧末值会写出"亚光速→超巡，速度 5 亿 km/s"这种自相矛盾的数字
                    " 判定速度=${formatSpeedKmPerSecond(transition.speedAtShiftKmPerSecond)} km/s"
            }
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-TIER: ${previous.name} → ${tier.name}" +
                " 杆位=${formatFixed(session.throttleLever())}" +
                detail,
        )
    }

    /**
     * 调试：跃迁目标与相位**变化那一次**打一行，倒计时期间每秒打一行。
     *
     * M3 的验收只看这几行：锁到了谁、进入哪个相位、倒计时是否在走、最后是怎么退出的。
     * 每帧都打会把 logcat 灌满（跃迁档一帧就能跨完一档），所以全部按"变化"触发。
     *
     * @param session 驾驶会话
     * @param deltaSeconds 本帧时长（秒），用于给倒计时日志计时
     */
    /**
     * 写一行**全流程阶段**日志，并让 [flowWatchdog] 按该阶段重新计时。
     *
     * 所有阶段边沿都走这里（不要直接调 `FlightTrace.flow`）：看门狗的"当前阶段"
     * 必须与日志里的 `stage=` 同源，否则会出现"日志写着降落、看门狗还在盯跃迁"。
     *
     * @param stage 阶段
     * @param step 动作令牌（`ENTER` / `OK` / `REJECT` / `TICK` …）
     * @param detail 读数（`key=value`，空串 = 不带）
     */
    private fun flowStage(stage: FlowStage, step: String, detail: String = "") {
        flowWatchdog.note(stage, step, System.nanoTime() * NANOS_TO_SECONDS)
        FlightTrace.flow(stage, step) { detail }
    }

    /** `WarpPhase` → 全流程阶段（只服务日志词汇表，不参与任何判定）。 */
    private fun flowStageOf(phase: WarpPhase): FlowStage =
        when (phase) {
            WarpPhase.IDLE -> FlowStage.WARP_LOCK
            WarpPhase.ALIGNING -> FlowStage.WARP_ALIGN
            WarpPhase.CHARGING -> FlowStage.WARP_CHARGE
            WarpPhase.TRANSIT -> FlowStage.WARP_TRANSIT
            WarpPhase.ARRIVED -> FlowStage.WARP_ARRIVE
            // 错过目标仍在跃迁途中（被改判"越过"后由会话决定后续），归到跃迁段
            WarpPhase.MISSED -> FlowStage.WARP_TRANSIT
        }

    /** `SurfacePhase` → 全流程阶段（`IDLE` = 流程结束 / 未开始）。 */
    private fun flowStageOf(phase: SurfacePhase): FlowStage =
        when (phase) {
            SurfacePhase.IDLE -> FlowStage.FLIGHT_RESUME
            SurfacePhase.APPROACH -> FlowStage.SURFACE_APPROACH
            SurfacePhase.LEVEL -> FlowStage.SURFACE_LEVEL
            SurfacePhase.SCAN -> FlowStage.SURFACE_SCAN
            SurfacePhase.DESCENT -> FlowStage.SURFACE_DESCENT
            SurfacePhase.DOCKED -> FlowStage.DOCKED
            SurfacePhase.TAKEOFF -> FlowStage.TAKEOFF
            // 取证悬停不是产品阶段：挂在接近段里，不额外发明一个流程令牌
            SurfacePhase.HOVER -> FlowStage.SURFACE_APPROACH
        }

    /**
     * 每秒推进一次看门狗；某段停留超过正常上限时写 `FLOW … step=STALL`。
     *
     * 只报告一次（见 [FlowWatchdog]），不会每帧刷屏。
     */
    private fun tickFlowWatchdog() {
        val stall = flowWatchdog.tick(System.nanoTime() * NANOS_TO_SECONDS) ?: return
        FlightTrace.flow(stall.stage, "STALL") {
            String.format(
                Locale.US,
                "dwell=%.1fs limit=%.1fs last_step=%s（该段没有往下走；只告警，不改流程）",
                stall.dwellSeconds,
                stall.limitSeconds,
                stall.step,
            )
        }
    }

    /**
     * 切换地表模式（`FLIGHT` ⇄ `LANDING`），并写一行 `STATE` / `FLOW`。
     *
     * 为什么集中成一个入口：模式是"地板高度 / 触地锁存 / 能否再降落"的总开关，
     * 旧代码有 6 处直接赋值，任何一处漏改都会留下"读数说在飞、船却被 5 m 地板钉住"
     * 这种两份状态（审查 `module-gap-audit-2026-11-22` #15 的同一类）。
     *
     * @param next 新模式
     * @param reason 切换原因（只进日志）
     */
    private fun enterSurfaceMode(next: SurfaceContactMode, reason: String) {
        val previous = surfaceMode
        if (previous == next) return
        surfaceMode = next
        FlightTrace.line(TraceChannel.STATE) {
            "模式 $previous → $next 原因=$reason" +
                " 地板=${formatFixed(next.floorAltitudeM.toFloat())}m"
        }
        flowStage(
            if (next == SurfaceContactMode.LANDING) FlowStage.SURFACE_APPROACH else FlowStage.FLIGHT_RESUME,
            "MODE",
            "模式=$previous→$next 原因=$reason 地板=${formatFixed(next.floorAltitudeM.toFloat())}m",
        )
    }

    /**
     * 记录贴地带四层装饰的**可见性边沿**（天空穹顶 / 云穹顶 / 云团 / 太阳盘）。
     *
     * 这四层的显示与收起是逐帧决定的，但只有"变了一次"值得写日志：贴地时每帧都写
     * 会把阶段行淹掉。四层各自一个字段，不合并成一个签名 —— 需要知道的是**哪一层**
     * 掉了（"窗外一片黑"与"云没画"是两条不同的根因）。
     *
     * @param skyDome 天空穹顶这一帧是否在画
     * @param cloudDome 云穹顶这一帧是否在画
     * @param cloudPuffs 云团粒子这一帧是否在画
     * @param sunDisk 太阳盘这一帧是否在画
     * @param label 天体标签（只进日志）
     */
    private fun noteRenderVisibility(
        skyDome: Boolean,
        cloudDome: Boolean,
        cloudPuffs: Boolean,
        sunDisk: Boolean,
        label: String,
    ) {
        val stage = flowWatchdog.stage?.token ?: "?"
        if (flowSkyDomeShown != skyDome) {
            flowSkyDomeShown = skyDome
            FlightTrace.line(TraceChannel.RENDER) {
                "天空穹顶 ${if (skyDome) "亮起" else "收起"} 天体=$label 阶段=$stage"
            }
        }
        if (flowCloudDomeShown != cloudDome) {
            flowCloudDomeShown = cloudDome
            FlightTrace.line(TraceChannel.RENDER) {
                "云穹顶 ${if (cloudDome) "亮起" else "收起"} 天体=$label 阶段=$stage"
            }
        }
        if (flowCloudPuffsShown != cloudPuffs) {
            flowCloudPuffsShown = cloudPuffs
            FlightTrace.line(TraceChannel.RENDER) {
                "云团粒子 ${if (cloudPuffs) "亮起" else "收起"} 天体=$label 阶段=$stage"
            }
        }
        if (flowSunDiskShown != sunDisk) {
            flowSunDiskShown = sunDisk
            FlightTrace.line(TraceChannel.RENDER) {
                "太阳盘 ${if (sunDisk) "亮起" else "收起"} 天体=$label 阶段=$stage"
            }
        }
    }

    private fun logWarpState(session: FlightSession, deltaSeconds: Float) {
        val warp = session.warp
        val target = warp.target

        // ① 目标变化：锁定 / 清空各一行。层级与距离都要打，否则无法判断"锁的对不对"
        val targetId = target?.id
        if (targetId != lastLoggedWarpTargetId) {
            lastLoggedWarpTargetId = targetId
            // 全流程证据：锁定 / 清空是"这一趟从哪开始"的起点，脚本按它切分 run
            flowStage(
                FlowStage.WARP_LOCK,
                if (target == null) "CLEAR" else "LOCK",
                "目标=${target?.name ?: "无"} 层级=${target?.kind?.label ?: "无"} 所在=${session.location.describe()}",
            )
            Log.i(
                TAG_EDITOR_HOST,
                if (target == null) {
                    "WARP-TARGET: 清空（所在=${session.location.describe()}）"
                } else {
                    val aim = session.lastAim
                    "WARP-TARGET: 锁定 ${target.name}" +
                        " 层级=${target.kind.label}" +
                        " 距离=${formatWarpDistance(target.distanceLightYears)}" +
                        " 角距=${aim?.let { "%.1f°".format(Locale.US, it.angularDistanceDegrees) } ?: "未知"}" +
                        " 来源=${if (aim?.viaFallback == true) "兜底（瞄准锥外）" else "瞄准"}" +
                        " 所在=${session.location.describe()}"
                },
            )
        }

        // ①.5 无目标跃迁：已经进跃迁档却锁不到目标（船头 8° 内没有可捕获目标）
        //
        // 2026-11-18 改：自动补锁只认瞄准锥（见 `WarpTargeting.acquireKind`）。所以
        // "进了跃迁档但没有目标"变成一种**正常状态**，必须在这里说清原因 ——
        // 否则日志上只会看到 `WARP-TARGET: 清空`，读起来像锁定被谁弄丢了。
        val targetlessTier = if (target == null && session.tier().isJump) session.tier() else null
        if (targetlessTier != lastLoggedTargetlessTier) {
            lastLoggedTargetlessTier = targetlessTier
            if (targetlessTier != null) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP-TARGET: 无目标跃迁（船头 ${"%.0f".format(WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES)}° " +
                        "内没有可捕获目标，按当前档位 ${targetlessTier.titleEn} 直线飞行；" +
                        "转到目标 8° 内会自动补锁）",
                )
            }
        }

        // ①.8 自动朝向接管 / 交回：只在边沿打一行，心跳会刷屏
        //
        // 自动朝向是"姿态单一所有者"的竞争者之一（另一个是 `applyWarpAlignment`）。日志里
        // 必须能看出**谁在写姿态**，否则模拟器上手感异常无法归因（玩家以为自己按了没反应）。
        val autoFacing = session.autoFacingActive
        if (autoFacing != lastLoggedAutoFacing) {
            lastLoggedAutoFacing = autoFacing
            Log.i(
                TAG_EDITOR_HOST,
                if (autoFacing) {
                    val command = session.autoFacingCommand
                    "AUTO-FACE: 接管 目标=${target?.name ?: "无"}" +
                        " 偏航段=${command.yawSegment.name}" +
                        " 俯仰段=${command.pitchSegment.name}" +
                        " 偏航轴=${"%+.2f".format(Locale.US, command.yawAxis)}" +
                        " 俯仰轴=${"%+.2f".format(Locale.US, command.pitchAxis)}"
                } else {
                    "AUTO-FACE: 交回（档位=${session.tier().titleEn} 相位=${warp.phase.name}）"
                },
            )
        }

        // ② 相位变化：0.6 s 对齐 → 3 s 充能 → 跃迁 → 抵达，一步一行
        val phase = warp.phase
        val previousPhase = lastLoggedWarpPhase
        lastLoggedWarpPhase = phase
        if (previousPhase == null) return
        if (previousPhase != phase) {
            warpCountdownLogElapsedSeconds = 0f
            Log.i(
                TAG_EDITOR_HOST,
                "WARP-PHASE: ${previousPhase.name} → ${phase.name}" +
                    " 目标=${target?.name ?: "无"}" +
                    " 充能=${formatFixed(warp.chargeProgress)}" +
                    " 倒计时=${warp.countdownSeconds?.let { "%.1f s".format(Locale.US, it) } ?: "未进入"}" +
                    " 档位=${session.tier().titleEn}" +
                    " 状态=${warp.statusText()}",
            )
            // TRACE-PROBE(P06) 跃迁相位变化：对齐 → 充能 → 跃迁 → 窗口 → 抵达。
            FlightTrace.event(TraceChannel.WARP, TraceCounters.WARP_PHASE) {
                "相位 ${previousPhase.name} → ${phase.name} 目标=${target?.name ?: "无"}" +
                    " 充能=${formatFixed(warp.chargeProgress)}" +
                    " 倒计时=${warp.countdownSeconds?.let { "%.1f s".format(Locale.US, it) } ?: "未进入"}" +
                    " 档位=${session.tier().titleEn} 所在=${session.location.describe()}"
            }
            // 全流程证据：相位边沿是"跃迁这一段走到哪"的唯一权威
            flowStage(
                flowStageOf(phase),
                "ENTER",
                "from=${previousPhase.name} 目标=${target?.name ?: "无"}" +
                    " 充能=${formatFixed(warp.chargeProgress)}" +
                    " 档位=${session.tier().titleEn} 所在=${session.location.describe()}",
            )
        }

        // ③ 退出窗口：只在跃迁途中、且 10 s 窗口已打开时每秒一行
        val countdown = warp.countdownSeconds
        // ③.5 等待目标天体加载：门没开的时候没有倒计时，但玩家与排查都需要看见这件事
        if (phase == WarpPhase.TRANSIT && warp.awaitingTargetLoad) {
            if (lastLoggedAwaitingLoad.not()) {
                lastLoggedAwaitingLoad = true
                flowStage(
                    FlowStage.WARP_WINDOW,
                    "WAIT_LOAD",
                    "目标=${target?.name ?: "目标"}（天体未就绪，不开窗口、不到站）",
                )
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP-WAIT-BODIES: 目标天体未就绪，暂不开退出窗口 目标=${target?.name ?: "目标"}",
                )
            }
            warpCountdownLogElapsedSeconds = 0f
            return
        }
        lastLoggedAwaitingLoad = false
        // ③.55 速度距离匹配补偿：天体已就绪、飞行时间还没对上。这段可能为 0 s
        if (phase == WarpPhase.TRANSIT && warp.awaitingDistanceMatch) {
            if (lastLoggedAwaitingMatch.not()) {
                lastLoggedAwaitingMatch = true
                flowStage(
                    FlowStage.WARP_WINDOW,
                    "WAIT_MATCH",
                    "剩余=" + (warp.matchingSecondsLeft?.let { "%.1f s".format(Locale.US, it) } ?: "未知") +
                        " 目标=${target?.name ?: "目标"}（天体已就绪，正在匹配速度与距离）",
                )
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP-WAIT-MATCH: 天体已就绪，正在匹配速度与距离 剩余=" +
                        (warp.matchingSecondsLeft?.let { "%.1f s".format(Locale.US, it) } ?: "未知") +
                        " 目标=${target?.name ?: "目标"}",
                )
            }
            warpCountdownLogElapsedSeconds = 0f
            return
        }
        if (lastLoggedAwaitingMatch) {
            lastLoggedAwaitingMatch = false
            // 只有**真的开了窗口**才算"进入退出窗口"。等待匹配的结束还有两种别的原因：
            // 抵达航点后换目标（`handleArrival` 清了两个门）与取消跃迁 —— 那两种情况下
            // 下一帧就会打 `WARP-WAIT-MATCH`，先冒一行"进入 10 s 窗口"会把验证带偏
            //（2026-11-15 复盘：星系航点降档那一刻打出了这条日志，实际门还关着，
            //  剩余 27893.7 s）。
            if (countdown != null) {
                Log.i(
                    TAG_EDITOR_HOST,
                    "WARP-WINDOW-OPEN: 进入 %.0f s 退出窗口 目标=${target?.name ?: "目标"}（此窗口内拉回油门即抵达）"
                        .format(Locale.US, WarpTransit.COUNTDOWN_SECONDS),
                )
                // TRACE-PROBE(P07) 退出窗口打开：跃迁的最后 10 s，之后每秒一行剩余时间。
                FlightTrace.line(TraceChannel.WARP) {
                    "退出窗口打开 剩余=%.0f s 目标=${target?.name ?: "目标"}"
                        .format(Locale.US, WarpTransit.COUNTDOWN_SECONDS)
                }
                flowStage(
                    FlowStage.WARP_WINDOW,
                    "OPEN",
                    "剩余=%.0fs 目标=${target?.name ?: "目标"}"
                        .format(Locale.US, WarpTransit.COUNTDOWN_SECONDS),
                )
            }
        }
        // ③.6 船头候选变化：候选是"锁定"按钮的唯一依据，变化那一次打一行。
        //     候选由每帧的锥检索算出（不写锁定），所以这里只记边沿，不刷屏。
        val candidate = session.headingCandidate?.target
        if (candidate?.id != lastLoggedHeadingCandidateId) {
            lastLoggedHeadingCandidateId = candidate?.id
            Log.i(
                TAG_EDITOR_HOST,
                "WARP-CANDIDATE: ${candidate?.let { "${it.name}（${it.kind.label}）" } ?: "无（视野内没有可锁定目标）"}" +
                    " 可锁=${session.canLockHeadingCandidate} 已锁=${target?.name ?: "无"}",
            )
        }
        if (phase != WarpPhase.TRANSIT || countdown == null) {
            warpCountdownLogElapsedSeconds = 0f
            return
        }
        warpCountdownLogElapsedSeconds += deltaSeconds
        if (warpCountdownLogElapsedSeconds < WARP_COUNTDOWN_LOG_INTERVAL_SECONDS) return
        warpCountdownLogElapsedSeconds = 0f
        Log.i(
            TAG_EDITOR_HOST,
            "WARP-WINDOW: 退出窗口剩余 %.1f s 目标=%s（此窗口内拉回油门即抵达）"
                .format(Locale.US, countdown, target?.name ?: "目标"),
        )
        // TRACE-PROBE(P08) 窗口每秒读数：剩余时间 / 速度 / 档位，用来对齐"什么时候抵达"。
        FlightTrace.line(TraceChannel.WARP) {
            String.format(
                Locale.US,
                "窗口剩余=%.1f s 目标=%s 速度=%.3e km/s 档位=%s",
                countdown,
                target?.name ?: "目标",
                session.state.value.velocity.forwardKmPerSecond,
                session.tier().titleEn,
            )
        }
        // 全流程证据：窗口内每秒一行，脚本据此判断"窗口在走，不是卡住"
        flowStage(
            FlowStage.WARP_WINDOW,
            "TICK",
            String.format(
                Locale.US,
                "剩余=%.1fs 速度=%.3e km/s 档位=%s 目标=%s",
                countdown,
                session.state.value.velocity.forwardKmPerSecond,
                session.tier().titleEn,
                target?.name ?: "目标",
            ),
        )
    }

    /**
     * 两组输入之间**变化量最大**的那个轴。
     *
     * @param current 当前快照
     * @param previous 上一次记日志的快照；`null` 表示第一次
     * @return `0..1` 之间的最大变化量
     */
    private fun inputAxisMaxDelta(current: FlightInput, previous: FlightInput?): Float {
        if (previous == null) return 1f
        return maxOf(
            kotlin.math.abs(current.yaw - previous.yaw),
            kotlin.math.abs(current.pitch - previous.pitch),
            kotlin.math.abs(current.roll - previous.roll),
            kotlin.math.abs(current.strafeRight - previous.strafeRight),
            kotlin.math.abs(current.strafeUp - previous.strafeUp),
            kotlin.math.abs(current.longitudinal - previous.longitudinal),
        )
    }

    /** 三位小数（日志里对齐用）。见 `TelemetryText.formatFixed`。 */

    /**
     * 调试：每 [STAR_DUST_LOG_INTERVAL_SECONDS] 秒打一组星尘状态行。
     *
     * 只读模型、不产生任何行为。核心判据（都能在日志里直接读出，不必靠肉眼）：
     *
     * | 飞行动作 | 判据 |
     * | --- | --- |
     * | 静止 | 每窗亮度 = 0.00，且光条数不清零（几何仍在，只是不发光） |
     * | 前进 | 每窗「流向(窗局部)」的 `z` 分量：前窗 > 0、后窗 < 0、左右窗 z ≈ 0 |
     * | 原地翻滚 | 每窗 `∠残余` 在走，`流向` 的 z 分量 ≈ 0（**不能**有前后方向） |
     * | 原地偏航 | 左右窗流向的 z 分量符号相反（`ω × p` 的 z 分量 ∝ p_x） |
     * | 转向 / 翻滚 | 残转轴点积 = +1.000（BUG-0039 §7B.4 候选 B） |
     *
     * 残转轴判据（P1）：`残转轴(Stage)` 与 `normalize(−Δ·ω̂)` 的点积必须是 **+1.000**。
     * 点积 ≈ −1 ⇒ 残余转动符号反了。P1 下各窗残转轴应相同（共享 Stage 场）。
     *
     * @param dust 星尘驱动器（调用方保证非空）
     * @param windows 本帧窗面基底（与 [StarDustRig.advance] 同一份）
     * @param shipFrame `Δ`：船体 → 舱室（[FlightState.modelAttitude]）
     * @param angularBodyRadPerSecond 船体角速度（rad/s）
     * @param deltaSeconds 本帧秒数（只用于节流累计）
     */
    private fun logStarDustState(
        dust: StarDustRig,
        windows: List<StarDustWindowFrame>,
        shipFrame: FlightQuat,
        angularBodyRadPerSecond: Vec3,
        deltaSeconds: Float,
    ) {
        dustLogElapsedSeconds += deltaSeconds
        if (dustLogElapsedSeconds < STAR_DUST_LOG_INTERVAL_SECONDS) return
        dustLogElapsedSeconds = 0f
        val nose = dustNoseStageDirection?.describe() ?: "无"
        Log.i(
            TAG_EDITOR_HOST,
            "STAR-DUST: 窗数=${dust.windowCount} 峰值活动度=${dust.peakActivity().round2()} " +
                "亮度=${dust.peakIntensity().round2()} 实体=${space?.starDustEntityCount ?: 0} " +
                "换网格=${dustMeshUpdateCount} 船头(Stage)=$nose",
        )
        Log.i(TAG_EDITOR_HOST, "STAR-DUST-BAKE: ${dust.bakeDiagnostics()}")
        val angularSpeed = angularBodyRadPerSecond.length()
        val omegaHatBody =
            if (angularSpeed > RESIDUAL_AXIS_OMEGA_EPSILON) {
                angularBodyRadPerSecond / angularSpeed
            } else {
                null
            }
        // 先取一次逐窗残余补间：下面的 `streaksOf` 会把该窗的重烘计时清零，
        // 之后再算"两次重烘之间这批几何被平移了多远"会恒为 0
        val residualFrames = dust.framesNow()
        windows.forEachIndexed { index, window ->
            val flow = dust.flowDirectionOf(index)
            val flowText = flow.describe()
            // 流向沿"窗外方向"的分量：前进时应当是负的（尘埃朝观察者流来）
            val outwardDot = Vec3.dot(flow, window.outwardAxis).round2()
            val residualTravel = residualFrames.getOrNull(index)?.residualTravelM?.length() ?: 0f
            val streaks = dust.peekStreaksOf(index)
            val meanLength =
                if (streaks.isNullOrEmpty()) {
                    0f
                } else {
                    streaks.sumOf { (it.head - it.tail).length().toDouble() }.toFloat() / streaks.size
                }
            // 长度档直方图：验收"5 档真的都在出现、而且速度越快高档越多"的唯一硬证据
            val histogram = dust.levelHistogramOf(index)
            val residualAxis = dust.residualRotationOf(index).rotationAxis()
            val expectedAxis =
                if (omegaHatBody != null) {
                    // P1：normalize(−Δ · ω̂_body)，Stage，与窗旋无关
                    (shipFrame.rotate(omegaHatBody) * -1f).normalized()
                } else {
                    Vec3.ZERO
                }
            val axisDotText =
                if (residualAxis.lengthSquared() > RESIDUAL_AXIS_LENGTH_SQ_EPSILON &&
                    expectedAxis.lengthSquared() > RESIDUAL_AXIS_LENGTH_SQ_EPSILON
                ) {
                    Vec3.dot(residualAxis, expectedAxis).round3()
                } else {
                    "静止"
                }
            Log.i(
                TAG_EDITOR_HOST,
                "STAR-DUST 窗#$index(id=${window.windowId}) 中心=${window.centerStageM.describe()} " +
                    "孔径=${window.apertureHalfWidthM.round3()}x${window.apertureHalfHeightM.round3()}m " +
                    "残移=${residualTravel.round3()}m " +
                    "流向(窗局部)=$flowText " +
                    "流向·窗外=$outwardDot " +
                    "光条数=${streaks?.size ?: 0} 平均拖尾=${meanLength.round3()}m " +
                    "长度档(1→5)=${histogram.joinToString("/")} " +
                    "残转轴(Stage)=${residualAxis.describe()} " +
                    "期望轴=${expectedAxis.describe()} 点积=$axisDotText " +
                    // 渲染侧读回：数据层"有 40 条"不等于画面上有东西（BUG-0055）
                    "渲染[${space?.starDustRenderProbe(index) ?: "无 space"}]",
            )
        }
    }

    /**
     * 调试：没有点击也把平板的三级界面走一遍。
     *
     * 为什么需要它：模拟器的空间面板**收不到可靠的指针事件**（KB C13），
     * "点图标 → 进应用 → 切页 → 返回"这条链路没法用鼠标验。这段代码直接驱动
     * [TabletShellState]，配合 `TABLET-UI` 日志就能证明导航状态机是通的；
     * 剩下的"像素画得对不对"仍需截图判读。
     */
    private fun runTabletTour() {
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检开始（DEBUG_TABLET_UI_TOUR）")
        shell.openPorthole()
        PortholePage.entries.forEach { page ->
            shell.showPortholePage(page)
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation}")
        }
        // 逐级返回：子页 → 概览 → 主屏，再从主屏退一次（应当被拒绝）
        while (shell.back()) {
            Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation}")
        }

        // 齿轮设置 / 驾驶台：只有一个页面，进出各记一行。
        // 这两条路线是 2026-11-01 新增的（4K⇄8K 画质、6 自由度操控），
        // 巡检是它们在模拟器里唯一能被脚本证明"接上了"的方式。
        shell.openSettings()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")
        shell.back()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")
        shell.openFlight()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")
        shell.back()
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检 ${shell.lastNavigation} route=${shell.route}")

        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 平板巡检结束 route=${shell.route}")
    }

    /**
     * 调试自动演示：没有点击也要能验证"编辑状态 → 场景实体"这条链路。
     *
     * 为什么需要它：模拟器给空间面板的**触摸路径未验证**（R2 只验证了"画得出来"）。
     * 如果面板收不到点击，界面验证就会卡在"按钮按不动"。这段演示直接调状态机，
     * 把两个多边形叠起来并确定，用截图判读窗是否出现在墙上。
     */
    private fun runAutoDemo(editorState: PortholeEditorState) {
        Log.i(TAG_EDITOR_HOST, "EDITOR-HOST: 自动演示开始（DEBUG_PORTHOLE_EDIT_DEMO）")
        editorState.polygonSideCount = 6
        editorState.startNewWindow()
        editorState.polygonSideCount = 8
        editorState.addShapeToCurrent()
        editorState.confirm()
        Log.i(
            TAG_EDITOR_HOST,
            "EDITOR-HOST: 自动演示结束 records=${registry.snapshot().size}",
        )
    }

    /**
     * 调试自动飞行：没有点击也把六个自由度走一遍。
     *
     * 为什么需要它：模拟器的空间面板**收不到可靠的指针事件**（KB C13），
     * "按住按钮 → 星空转"这条链路没法用鼠标验。这里按时间表直接调
     * [FlightControl]，配合 `FLIGHT-AUTOPILOT` 日志与前后截图就能证明
     * "姿态 → 天球旋转"是通的；剩下的"按钮点得动"仍需真机验。
     *
     * @param elapsedSeconds 自动演示开始后经过的秒数
     */
    private fun applyAutopilot(elapsedSeconds: Float) {
        val segment = AUTOPILOT_TIMELINE.indexOfLast { elapsedSeconds >= it.fromSeconds }
        if (segment == autopilotSegment) return
        autopilotSegment = segment
        val session = flight ?: return
        session.releaseAll()
        val operation = AUTOPILOT_TIMELINE.getOrNull(segment)?.operation
        if (operation != null) session.press(operation)
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-AUTOPILOT: t=${elapsedSeconds.round1()}s -> ${operation?.name ?: "松手"}",
        )
    }

    /**
     * 让会话按**真实时间**前进一帧；档位钻取打开时改成多个固定子步。
     *
     * ## 为什么要分子步
     *
     * 模拟器在头姿静止时只有约 1 fps（按需渲染），而"爬满一档"需要约 2 s 模拟时间、
     * 且 [FlightDynamics.MAX_STEP_SECONDS] 会把每帧 dt 截到 0.1 s —— 于是墙钟上
     * 跑完一档要 20 s 以上，五档全验要好几分钟。
     *
     * 子步就是**多积分几次**，不改任何动力学常量：0.1 s × [TIER_DRILL_STEPS] 步
     * 等价于让模拟时间按 [TIER_DRILL_TIME_SCALE] 倍速前进。钻取的时间表用的也是
     * 同一个倍速，所以"该升档的时刻"与日志对得上。
     *
     * @param session 驾驶会话
     * @param deltaSeconds 本帧真实时长（秒）
     * @return 推进后的状态
     */
    private fun advanceSession(session: FlightSession, deltaSeconds: Float): FlightState {
        if (!drillEnabled) return session.advanceBy(deltaSeconds)
        var latest = session.state.value
        repeat(TIER_DRILL_STEPS) {
            latest = session.advanceBy(TIER_DRILL_STEP_SECONDS)
            // 一个压缩帧里可能连升两档（速度跨了数量级），逐子步记才不会把中间那档漏掉
            logTierTransition(session)
            // 跃迁相位同理：对齐 0.6 s + 充能 3 s 在压缩帧里是 0.6 s 的墙钟，
            // 只在帧末看一次会漏掉 ALIGNING（日志里会显得"IDLE 直接跳 TRANSIT"）
            logWarpState(session, TIER_DRILL_STEP_SECONDS)
        }
        return latest
    }

    /**
     * 调试：按时间表摆推力杆（M2 档位钻取的唯一驱动）。
     *
     * 只在**进入新一段**时写杆位，段内不动：档位状态机要求速度爬到本档上限才升档，
     * 每帧重写同一个值只是白白触发输入更新日志。
     *
     * @param elapsedSeconds 钻取已经跑的秒数
     */
    private fun applyTierDrill(elapsedSeconds: Float) {
        // 两套时间表共用同一个驱动函数：它们都只是"按时间摆杆位"，
        // 差别只在验什么（M2 五档升降 vs M3 跃迁全链路）
        val timeline = if (DEBUG_WARP_DRILL) WARP_DRILL_TIMELINE else TIER_DRILL_TIMELINE
        val segment = timeline.indexOfLast { elapsedSeconds >= it.fromSeconds }
        if (segment == tierDrillSegment) return
        tierDrillSegment = segment
        val session = flight ?: return
        val step = timeline.getOrNull(segment) ?: return
        session.setThrottleLever(step.leverPosition)
        Log.i(
            TAG_EDITOR_HOST,
            "FLIGHT-DRILL: t=${elapsedSeconds.round1()}s 杆位=${formatFixed(step.leverPosition)}" +
                " 意图=${step.intentZh}",
        )
    }
}

/**
 * 是否启用"按时间表摆推力杆"的钻取（M2 档位钻取 / M3 跃迁钻取二选一）。
 *
 * 两个开关共用同一套驱动与相同的模拟时间倍速，只有时间表不同，
 * 所以这里合成一个判据，避免每处都写 `A || B` 而漏掉一处。
 */
private val drillEnabled: Boolean get() = DEBUG_TIER_DRILL || DEBUG_WARP_DRILL

/** 自动演示时间表见 `tablet/flightdemo/FlightDemoScript.kt`。 */

/* * HUD 刷新间隔（纳秒）：10 Hz。再快只会让面板文字抖动，看不出更多信息。
 */
private const val HUD_REFRESH_INTERVAL_NANOS = 100_000_000L

/**
 * 降落评估的刷新间隔（纳秒）：5 Hz（200 ms）。
 *
 * 一次评估要采 37 个点（每点一次 15 频带 fBm），盘面还要再采同一组 37 个点。
 * 判定量的变化尺度是米级：50 m/s 下 200 ms 走 10 m，远小于足迹直径（6.7 m 的判据带），
 * 10 Hz 与 5 Hz 在玩家眼里没有区别，而主线程成本差一倍。
 */
private const val LANDING_ASSESS_INTERVAL_NANOS = 200_000_000L

/**
 * 起飞段"地板复查"的上报带宽（米）：终点离地在这个带宽内才写一行。
 *
 * 取 2 m：起飞剖面从 100 m 地板起步，正常爬升 1 s 后（约 1 m/s 起）已经明显高于它；
 * 2 m 内还贴着地板说明这一帧的爬升很小，正是 BUG-0194 要观察的窗口。
 */
private const val FLOOR_TAKEOFF_PROBE_MARGIN_M: Double = 2.0

/**
 * 地板接触锁存的**释放余量**（米）：脚下离地高于「地板 + 它」才解除"贴到地板"锁存。
 *
 * 取 0.5 m：飞行地板 100 m 时约 0.5%，降落悬停 5 m 时 10%；比地形噪声大一个量级，
 * 又小于任何一次真实起飞第一帧的爬升。**不能取 0**：悬停在恰好地板高度时
 * `离地 − 地板 == 0`，取 0 会让锁存在"恰好等于"的浮点误差上抖动（BUG-0196 形态）。
 */
private const val FLOOR_CONTACT_RELEASE_MARGIN_M: Double = 0.5

/**
 * 「安全壳刷回」日志的最小间隔（纳秒）：1 s。
 *
 * 无高度场天体（黑洞）的钳位是**逐帧**成立的判据，但它不像地形地板那样有"接触锁存"：
 * 船可能停在壳面上被反复钳位（贴边飞行），所以用时间节流而不是状态锁存。
 * 1 s 与其它 1 Hz 读数（`贴地·接触` / `FLOOR_RESET`）对齐，取证时一行一行对得上。
 */
private const val SHELL_SNAP_LOG_INTERVAL_NANOS: Long = 1_000_000_000L

/**
 * `贴地·接触` 探针只对"离地小于这个高度"的天体上报（米）。
 *
 * 取 1 000 km：这个探针关心的是**有没有贴地 / 穿模**，1 000 km 之内才是"在它的大气 /
 * 低轨范围内"，再高就只是路过；同时避免把 1 Hz 的上报名额给几十 AU 外的天体占掉
 * （2026-11-25 实测：不设上限时 1 Hz 行全是几十 AU 外的小天体）。
 */
private const val SURFACE_CONTACT_PROBE_MAX_ALTITUDE_M: Double = 1_000_000.0

/**
 * 「表面世界拆场」的出带确认时间（秒）。
 *
 * 取 2.0：出带的抖动通常在 1–2 帧内回摆（交接门回差、视距判据卡边界、转头改变窗面
 * 覆盖判据），真机 72 Hz 下 2 s ≈ 144 帧、模拟器 15 fps 下 ≈ 30 帧，足够滤掉全部瞬时回摆；
 * 真正的"离开这个尺度"（跃迁 / 飞出星系 / 在系内飞远）至少是十几秒量级，晚 2 s 拆没有观感差别。
 *
 * **不能取 0**：拆一次要重建 36 块地形（约 18 s 墙钟，见 `BUG-0049` 第 19 次），
 * 卡在边界上反复拆会把落地变成幻灯片。
 *
 * **不能取更长**：留着不拆的代价是"太空里还挂着上一颗天体的地表世界"（BUG-0127），
 * 而用户口径是离开即拆。
 */
private const val SURFACE_TEARDOWN_DELAY_SECONDS: Double = 2.0

/**
 * `face window` 的有效性校验最多等多少帧（等天球层换到新姿态）。
 *
 * 取 30：真机 72 Hz 下约 0.4 s，模拟器慢帧（0.5–2 fps）下也有十几秒余量。
 * 等不到就说明姿态被别的写入者覆盖了 —— 那时要打"未生效"而不是继续等，
 * 否则取证步骤会以为"对齐成功"（2026-11-23 正是靠这一条才分清读写时序）。
 */
private const val FACE_CHECK_MAX_WAIT_FRAMES = 30

/**
 * 飞行存档的周期写盘间隔（游戏秒）。
 *
 * 3 s：`SharedPreferences` 写入 + fsync 是一次同步 IO（模拟器上 1–3 ms），
 * 每帧写会在长时间巡航天里白烧主线程；3 s 的丢失窗口对"重启回到上一处"完全够用，
 * 而**层级变化**是单独当场写的（见 `persistFlightIfDue`），跃迁到站不会丢。
 */
private const val FLIGHT_SAVE_INTERVAL_SECONDS = 3f

/**
 * 停靠状态恢复的最长等待（游戏秒，`P4-D6d-2`）。
 *
 * 恢复要等首帧降落评估把"脚下那颗天体的地形"填上才算成立。正常在 1 帧内就有；
 * 取 2 s（真机 72 Hz ≈ 144 帧、模拟器慢帧也够一整轮地形首块）是给"存档里的位置
 * 恰好解析不到地形"（生成器配方变了 / 天体被删）留的降级窗口 ——
 * 超时就退回飞行模式并记一行，而不是把船永远钉在 5 m 上。
 */
private const val RESTORE_DOCKED_TIMEOUT_SECONDS = 2f

/**
 * "站在传送门里"判定用的站立眼高（米）。
 *
 * 与 `universe/GalacticAim.playerEyePositionM()` 的 1.6 m 同一个口径（那里是 private 常量）。
 * 用途只有一个：把"眼位 − 眼高"当成脚底高度，与地板比较，判断玩家是不是**站着**在门的位置上。
 * 蹲下 / 坐到桌面上时这个差值会超出 `FLOOR_LEVEL_BAND_M`，那时不算站在门里。
 */
private const val PORTAL_STANDING_EYE_HEIGHT_M = 1.6f

/**
 * 气巨 / 冰巨允许出舱的最大眼高（米，相对流体层顶 10 bar）。
 *
 * 50 m 的理由：5 m 是停靠高度（`SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M`），
 * 留 10 倍余量吸收"停靠抖动 / 读数取整"；同时远小于云底（木星约 22.2 km），
 * 所以这个闸**不可能**在云层里放行出舱。超过它 EgressGate 退回 `BLOCKED_TERRAIN`，
 * 提示"这里站不住"——因为云里确实没有面可以站。
 */
private const val GAS_SEA_EGRESS_MAX_ALTITUDE_M = 50.0

/**
 * 舷窗布置落盘节流（秒）。
 *
 * 1 s：一次移动 / 换墙 / 删除就是一次变更，1 s 能把连续拖动合并成一次写盘；
 * 又短到"刚摆好就退出"几乎不会丢（退出时还有一次补写，见 `dispose()`）。
 * `SharedPreferences.commit()` 是同步 IO，不能按帧写。
 */
private const val PORTHOLE_SAVE_INTERVAL_SECONDS = 1f

/**
 * 换墙时重心距墙边的最小留白（米）。
 *
 * 5 cm：比房间扫描的厘米级抖动大，避免刚换完墙就被 D10 判成"重心出墙"而自动脱离。
 * 与平板「换墙」按钮共用这一个值。
 */
private const val PORTHOLE_WALL_ANCHOR_MARGIN_M = 0.05f

/**
 * 写进存档的"系内船位"上限（AU）：1 ly ≈ 63 241 AU。
 *
 * 取 1 ly：任何行星系的可见尺度（含奥尔特云）都在它以内，而"跃迁中途被强制掉档"
 * 会留下 10⁷–10⁹ AU 的伪位移 —— 那种值存下来，恢复后窗外所有天体都在无穷远。
 * 判据在组合根（`writeFlightSave`），这里只给一个可追溯的量级依据。
 */
private const val FLIGHT_SAVE_MAX_SYSTEM_DISTANCE_AU = 63_241.0

/**
 * 补锁的超时（秒）：星表还没解析到存档里的目标时，最多等这么久。
 *
 * 30 s：实测星表解析 1–3 s，日志里首次"星表就绪"约 2 s；留一个数量级余量，
 * 又不会让"目标 id 已变更 / 星表没装"这种永不可能成立的情况一直挂在待办里。
 */
private const val FLIGHT_SAVE_LOCK_RETRY_TIMEOUT_SECONDS = 30f

/**
 * 自动接近时"摆平姿态"的时间常数（秒）。
 *
 * 0.4 s：从 40° 倾角恢复到 5° 需要约 1.1 s（`1 - exp(-t/0.4)`），
 * 玩家看得到船体在转、但不会等太久；再快会像"瞬移"，再慢会让 `LEVEL` 段停很久。
 */
private const val LEVEL_ATTITUDE_TAU_SECONDS = 0.4

/**
 * 自动下降的退化判据（AU）：船位与天体中心距离小于它时不推进。
 *
 * 1e-12 AU ≈ 0.15 mm：远小于任何天体半径，只用来挡住除零；
 * 双精度在 1 AU 处的 ULP ≈ 9 km，所以这里不可能误判"贴地"。
 */
private const val DEGENERATE_DISTANCE_AU = 1e-12

/**
 * 航线导航的巡航杆位（`0..1`）。
 *
 * 0.95 取的是"本档前进行程接近满推、但不进入越界档"：`ThrottleLever.TRAVEL_ZONE_END = 0.96`，
 * 越过它就等于向飞控请求升档，自动驾驶会一路升到跃迁档去追一颗行星。留 1% 余量。
 */
private const val AUTOPILOT_CRUISE_LEVER = 0.95f

/**
 * 导航控制器把档位从超巡切到亚光速的距离倍数：`2.0 × 接近壳距`。
 *
 * 理由：壳内每帧都有"强制退超巡"闸门（`SurfaceProximity.shouldForceSublight`），
 * 若控制器在壳内继续请求超巡，两道闸会互相覆盖并每帧刷日志。
 * 2 倍壳距处切亚光速后，以 200 km/s 量级进壳只需几秒，是一段看得见的减速逼近。
 */
private const val WAYPOINT_SUPERCRUISE_SHELL_MULTIPLE = 2.0

/**
 * 到达判据的接近壳**余量**（比例）：船心距 ≤ `壳距 × (1 + 该值)` 就交接给地表接近。
 *
 * 0.02（地球约 64 km）不是"手感"，是**几何必需**：巡航瞄准的是"落点方向上的壳点"，
 * 船是**穿过**那一点，而不是停在球心距上。转向死区（1.0°）让航迹有一个几十公里的
 * 横向偏差 δ，最近球心距因此比壳面高 `δ² / (2·壳距)` —— 地球 50 km 偏差只有 0.4 km，
 * 但不留任何余量时浮点与死区都可能让它"永远差一点"，船飞过去而不交接。
 * 取 0.02 能吸收 δ 达约 600 km 的偏差，同时只让交接点高出约 64 km（对准段本来就在 200 km 以上）。
 */
private const val WAYPOINT_ARRIVAL_SHELL_TOLERANCE = 0.02

/**
 * 航线导航读数日志的间隔（纳秒）：1 Hz。
 *
 * 逐帧打会淹没其它日志；1 Hz 足够在模拟器验收时看出"偏差在收敛、距离在缩"。
 */
private const val WAYPOINT_STEER_LOG_INTERVAL_NANOS = 1_000_000_000L

/**
 * "天体几何暂缺"的容忍时长（秒）：2 s。
 *
 * 依据：现场实测只在**启动后第一帧**缺一次（天体表重建完就有）；2 s 覆盖几十帧，
 * 足以滤掉这种瞬时状态，又不会让真正的"标签根本不存在"一直静默地转。
 * 超过它的缺失按缺陷处理：放弃导航意图、写清等了多久，由航线超时把该航点记成跳过。
 */
private const val WAYPOINT_GEOMETRY_MISS_GRACE_SECONDS = 2.0

/**
 * 落点对准日志的间隔（纳秒）：1 Hz。
 *
 * 对准可能持续几十秒（上万公里大圆弧），1 Hz 足以看出"剩余米数在收敛、经纬度在爬"；
 * 逐帧打会与导航读数日志一起把 logcat 淹没。
 */
    private const val WAYPOINT_ALIGN_LOG_INTERVAL_NANOS = 1_000_000_000L

    /**
     * 垂直段剖面探针的采样间隔（纳秒）：1 s。
     *
     * 1 Hz 的理由：`LANDING-ALIGN` 也是 1 Hz，两份日志可以逐行对照；再快会让降落段
     * logcat 被探针刷满（实测下降段约 30 fps，10 Hz 就是每 3 帧一行）。
     */
    private const val DESCENT_PROFILE_LOG_INTERVAL_NANOS = 1_000_000_000L

    /**
     * 连续几次判定"偏慢 / 不动"才升级成 `告警=是`（BUG-0207）。
     *
     * 2 次 = 至少两秒都慢。取 2 的理由：一帧卡顿（重帧 90–300 ms）会污染单帧比值，
     * 但不会让两秒都偏慢；再大（3 次）会让"慢了一秒就复位"的情况看不见。
     */
    private const val DESCENT_PROFILE_ALERT_STREAK = 2

    /**
     * 两次采样允许的最大间隔（秒）：超过它就算"换段"，这一帧当首帧。
     *
     * 3 s = 采样间隔的 3 倍。取 3 的理由：这段代码跑在 30 fps 的帧里，正常间隔 ≤1.2 s；
     * 3 s 只可能是停靠 / 摆位 / 长卡帧之后，那时拿旧时间戳算秒速必然误报"不动"。
     */
    private const val DESCENT_PROFILE_STALE_SECONDS = 3.0

/**
 * 对准爬升的高度上限相对"接近壳高度"的比例：0.9。
 *
 * 接近壳（半角 72.5°）是"已抵达、由地表接近接管"的边界，再往上就退回系内巡航。
 * 留 10% 余量是为了不跨过它 —— 跨过会重新触发导航的到达判定，两个状态机抢同一次接近
 * （见 `PortholeEditorHost.alignCeilingAltitudeM`）。
 */
private const val ALIGN_CEILING_SHELL_FRACTION = 0.9

/**
 * 导航球目标光点 / 准星坐标采样的间隔（纳秒）：1 Hz。
 *
 * 这条采样要算两次开方 + 两次反余弦；逐帧写会把 logcat 刷满，也不利于事后比对。
 * 1 Hz 足够看出"偏离是在变大、收敛，还是来回抖"。
 */
private const val NAV_PROBE_LOG_INTERVAL_NANOS = 1_000_000_000L

/**
 * 追踪日志里"虚空星系层"名单最多列几颗。
 *
 * 12 是"能在一屏 logcat 里读完"的上限；富团成员可达几百颗，全列会把一行日志拉成几 KB，
 * 反而不好 grep。数量另有一个 `n=…` 字段，不会漏掉总数。
 */
private const val TRACE_GALAXY_LIST_LIMIT = 12

/**
 * 停靠构图重建的包络半角步长（度）。
 *
 * 0.25°：4 s 的滑行从 25° 到 30° 只重建 20 次（60 fps 下平均 12 帧一次），
 * 视觉上连续，又不会每帧重建 300 多片的网格（每帧重建 = BUG-0104 的形状）。
 */
private const val DOCKED_COMPOSITION_STEP_DEG = 0.25f

/**
 * 停靠构图重建的最小间隔（秒）：4 次/秒。
 *
 * 只在滑行结束**之后**生效（滑行本身要 20 次 / 4 s，压冷却会把刹车压成跳变）。
 * 远离速度到跃迁档时，角径每秒能变化上百度；单靠 0.25° 步长会每帧重建一次
 * 400 多片的网格（BUG-0104 的形状）。4 次/秒 = 每次重建最多 40 ms 的 20% 占用，
 * 而那个速度下结构 1 s 内就缩成一个点，重建之间的跳变看不出来。
 */
private const val DOCKED_COMPOSITION_COOLDOWN_SECONDS = 0.25f

/**
 * HUD 面板内容的重画间隔（纳秒）：4 Hz。
 *
 * 每次重画都要新注册一张 640×288 的贴图，四块各自独立判"内容有没有变"。
 * 60 Hz 重画四块会把显存池打满（KB C30），而 4 Hz 已经比人眼读一屏 4 行的速度快；
 * 姿态跟随是另一条路径，仍然每帧写。
 */
private const val HUD_PANEL_REDRAW_INTERVAL_NANOS = 250_000_000L

/** 纳秒 / 毫秒。帧预算判断用它换算（`System.nanoTime` 只给纳秒）。 */
private const val NANOS_PER_MILLISECOND = 1_000_000L

/** 纳秒 / 秒。`scene objects log` 的间隔换算用（间隔是秒，时钟是纳秒）。 */
private const val NANOS_PER_SECOND = 1_000_000_000L

/**
 * 逼近演示里白闪峰值的停留时长（演示秒）。
 *
 * 取 0.35 s：真实路径在峰值那一帧换天，硬切被换天盖着；演示不换天，
 * 留 0.35 s 才够 1 fps 的 Stage 至少命中一帧（KB C31），截图能拍到"全白"。
 */
private const val DEMO_FLASH_HOLD_SECONDS = 0.35

/**
 * 逼近演示里白闪的淡出时长（演示秒）。
 *
 * 取 0.30 s：再短会变成"白 → 黑"的硬切（看起来像崩），再长则整段白得发闷。
 */
private const val DEMO_FLASH_FADE_SECONDS = 0.30

/** 方向退化判据（米²）：平方长度小于它就不信这条视线，退回正前方。 */
private const val MINIMUM_DIRECTION_LENGTH_SQUARED = 1e-4f

/**
 * 存档里"方向可用"的判据（单位向量长度）：0.01。
 *
 * 存档的 `heading` / `frameForward` 是 Float 文本，正常值接近 1；
 * 0.01 只用来挡零向量与坏数据（写 0 表示"没记录"，见 [FlightSave] 的字段说明）。
 */
private const val MINIMUM_DIRECTION_LENGTH = 0.01f

/**
 * 「透镜船头可用」的判据（单位向量平方长度）。
 *
 * 0.5 ≈ 与单位长度差 ±29%：只用来挡 `Vec3.ZERO` 这类完全退化的值，
 * 真正的单位化由 `WarpLens.frameOf` 自己做（它自己会拒零向量）。
 */
private const val MINIMUM_FORWARD_LENGTH_SQUARED = 0.5f

/**
 * `galaxy sky` 不指定星系时用的演示 id。
 *
 * 与 `galaxy approach` 的演示 id 分开：天图只按 id 派生配方，不依赖场景状态，
 * 所以这里可以用任何合法 id；固定一个便于日志前后对照。
 */
private const val DEMO_SKY_GALAXY_ID = "galaxy:sky-bake-demo"

/**
 * 启动期单帧"可延后重活"的预算（毫秒）。
 *
 * 冷启动前几帧各有一份一次性开销：建一扇窗 ~1 s、一层深空网格 0.9–2 s、
 * 一扇星尘网格 ~1 s、首次类加载 + JIT 2 s。任何两块叠在同一帧就会逼近
 * WindowManager 的 5 s 输入分发超时（BUG-0049 残余）。
 *
 * 取 1200 ms：比最贵的一块（~2 s 的首次 systemCruise）小，所以它后面那块一定让开；
 * 稳态下这一帧到判断点通常只花了 < 30 ms，永远不会跳过（不影响正常补层）。
 */
private const val STARTUP_HEAVY_BUDGET_MS = 1200L

/**
 * 程序化天图的盘面倾角 / 滚转（度）。
 *
 * 必须与 `InteriorSkyParameters` 的默认 `poleTiltDegrees = 32` / `poleRollDegrees = 18`
 * **一致**：天图就是按这两个角把银河带画进贴图的，跟随的方位角要绕同一条银极转，
 * 否则带会绕错轴、飞起来往盘外翻。
 */
private const val PROCEDURAL_SKY_POLE_TILT_DEGREES = 32.0

/** 程序化天图的滚转（度）；见 [PROCEDURAL_SKY_POLE_TILT_DEGREES]。 */
private const val PROCEDURAL_SKY_POLE_ROLL_DEGREES = 18.0

/**
 * 视线离开四块面板多久自动收起（秒）。
 *
 * 3 s ≈ "低头看油门再抬头"的一次完整来回：比它短的离开不该引起闪动。
 * 四块**全部**超时才收起，只看一块时另外三块不该消失。
 */
private const val HUD_AUTOCOLLAPSE_SECONDS = 3.0

/** 拖动整组方位的死区（度）：小于它的变化不写状态，避免姿态微颤。 */
private const val HUD_AZIMUTH_DEAD_ZONE_DEGREES = 1.0f

/**
 * 抓取期间球能跟到多高的仰角上限（度，正负对称）。
 *
 * 为什么是 70°：球是朝向玩家的四边形，`orthogonalUp(toEye, UP)` 在 ±90°（正上方/正下方）
 * 退化（叉乘为零）；留 20° 余量既能让"把球往上提"看起来跟手，又不会把姿态算成 NaN。
 * 松手后球会自己滑回 −20°，所以这个上限只影响拖动过程中的观感。
 */
private const val HUD_HUB_DRAG_ELEVATION_LIMIT_DEGREES = 70f

/** 纳秒 → 秒。指向计时用秒，`System.nanoTime()` 给的是纳秒。 */
private const val NANOS_TO_SECONDS = 1e-9

/** 四块面板实体的名字前缀，后面接槽位名（日志里唯一标识）。 */
private const val HUD_PANEL_ENTITY_PREFIX = "HudPanel-"

/** 中央那颗球（整组旋转把手）的实体名。 */
private const val HUD_HUB_ENTITY_NAME = "HudHub"

/** 收起态图标的实体名。 */
private const val HUD_ICON_ENTITY_NAME = "HudIcon"

/** 手柄指向光标的实体名。 */
private const val HUD_CURSOR_ENTITY_NAME = "HudCursor"

/** 面板外侧"门框"竖线实体名的前缀，后面接槽位名。 */
private const val HUD_EDGE_LINE_ENTITY_PREFIX = "HudEdgeLine-"

/**
 * 标定物的默认前向距离（米）。
 *
 * 0.8 m 是"一臂略近"的距离：模型长 20 cm 时张角约 14°，能看清机头朝向与双垂尾；
 * 再近会被头动的视差放大成"在脸前晃"，再远就小得看不清姿态。
 * 与四个虚拟面板（1.15 m）错开一个深度，靠近时不会撞在一起。
 */
private const val NAV_ANCHOR_DEFAULT_FORWARD_M = 0.8f

/**
 * 标定物默认摆在眼高下方多少米。
 *
 * 0.28 m @ 0.8 m 前 → 仰角约 −19°，正好在四面板下缘（约 −20°）之下：
 * 抬头看面板、低头看球，两层信息不会互相遮挡。
 */
private const val NAV_ANCHOR_DEFAULT_BELOW_EYE_M = 0.28f

/**
 * 距离测试图的朝向下限（米）。
 *
 * 窗心与眼位的距离通常在 3–5 m，比这个小一个数量级就说明视口是坏的（或眼正好在窗心），
 * 那时算出来的方向是噪声，必须退回船头方向而不是把测试图摆到随机方向。
 */
private const val CHART_MINIMUM_FORWARD_LENGTH_M = 0.1f

/**
 * `target find` / `target lock` 最多列出多少条候选。
 *
 * 10：一张控制台回执能读完的上限。查 `a` 这种单字母会命中几十个目标，
 * 全列出来既读不完也会把 HTTP 响应撑长；真正要锁时应该给更具体的名称或 id。
 */
private const val MAX_TARGET_MATCHES = 10

/**
 * `target find <中心天体类型>`（黑洞 / 中子星 / 致密 …）最多列多少个恒星系。
 *
 * 与 [MAX_TARGET_MATCHES] 分开：同类型的目标动辄几百个（星图目标表 6 400 个恒星系里
 * 致密中心约占 6%），10 条足够挑一个"最近的"，再长只是噪声。
 */
private const val MAX_TYPE_MATCHES = 8

/**
 * `surface mm` 不给 `angle` 时用的像素张角（弧度）。
 *
 * 依据：产品窗约 2 m 处、单目约 2064×2208（KB 里记的是 1 mrad/像素量级），
 * 即**一个像素 ≈ 1 mrad**。它只影响"可见特征"那一行（多细的起伏还有 1 px），
 * 不影响深度量子与让位 —— 后两者与像素无关，别把这两件事混着读。
 */
private const val DEFAULT_MILLIMETER_TIER_ANGLE_RAD = 1.0e-3

/**
 * 薄壳法线让位的硬上限（米），与 [MillimeterTier.MAX_NORMAL_OFFSET_M] 同值。
 *
 * 留一份本地副本只为让"拒绝"那行的文案不必跨模块取常量；
 * 判据本身仍以 `MillimeterTier` 为准（那里有单测锁住），这里只用来决定理由怎么写。
 */
private const val MILLIMETER_TIER_MAX_NORMAL_OFFSET_M = 0.05

/**
 * 距离测试图设计布局的半幅（度）= 最大偏移 7° + 板半角 2°。
 *
 * 窗孔的视角半幅比它小就按比例收（见 `chartAngularScaleOf`）：
 * 板落到窗框外时，截图上的"没画出来"是假象，不是被测结论。
 */
private const val CHART_DESIGN_HALF_SPAN_DEGREES = 9.0

/**
 * 深度图卡首次建件的默认距离（米）。
 *
 * 取 **1 km** 而不是最坏的 40 km：1 km 是这一轮四个档位里唯一 "几何 / 浮点 / 深度都不该出问题"
 * 的对照档。连它都判不出 10 m 间隔，说明问题不在精度而在"深度测试 / 写深度根本没开" ——
 * 那 40 km 档的读数就没有意义。四档顺序也按"从安全到最坏"推进。
 */
private const val DEFAULT_DEPTH_CHART_DISTANCE_M = 1_000f

/**
 * 深度图卡对窗孔短边的**填充率**：0.85。
 *
 * 留 15% 余量：格子的红边要在窗框内留出几个像素的纯色背景，否则判"红边在不在"时
 * 会把窗框当红边。再小则格子退化到几十像素，抗锯齿会把格心染成中间色。
 */
private const val DEPTH_CHART_FILL_SHARE = 0.85

/**
 * 深度图卡每格半角的下限（度）：0.8。
 *
 * 换算到 2064 像素宽、约 90° 视场上约 18 px 半角 —— 再小格心就只剩十几个像素，
 * "蓝 / 红"会被抗锯齿平均成紫色，读不出结论。
 */
private const val DEPTH_CHART_MIN_HALF_ANGLE_DEG = 0.8

/**
 * 深度图卡每格半角的上限（度）：6.4。
 *
 * 6.4° × 2 格宽 + 间隙 ≈ 23° 横向半幅，已经接近整墙风挡的短边半角；
 * 再大就会被窗框切掉（切掉的格子读成"没画出来"，是假象）。
 */
private const val DEPTH_CHART_MAX_HALF_ANGLE_DEG = 6.4

/**
 * `nav aim` 认为"目标点太近、方向没有意义"的距离下限（米）。
 *
 * 1 cm：小于它时 `normalize(目标 − 眼)` 会被房间里的噪声放大成任意方向，
 * 解出来的姿态看起来"随机乱转"，排查时会误判成姿态算错。
 */
private const val AIM_MIN_DISTANCE_M = 0.01f

/** 方形光效实体名的前缀，后面接槽位名与序号。 */
private const val HUD_PORTAL_GLOW_ENTITY_PREFIX = "HudPortalGlow-"

/**
 * 眼睛位置采样间隔（纳秒）：历史 10 Hz；2026-11-03 起跟死每帧读，常量仅留兼容。
 *
 * 天球球心只在走过 1 cm 时才写 ECS（`SkyEyeAnchor.SNAP_METERS`），所以采样比帧率低
 * 两个数量级也不会被看出来；而 `latestData` 是一次跨进程调用，每帧读是白付开销。
 */
private const val EYE_SAMPLE_INTERVAL_NANOS = 100_000_000L

/** 眼位日志前几次逐条打（之后每 [EYE_LOG_EVERY] 次一条，避免走动时刷屏）。 */
private const val EYE_LOG_VERBOSE_LIMIT = 5

/** 眼位日志的抽样间隔。 */
private const val EYE_LOG_EVERY = 50

/** 一位 / 两位 / 三位小数格式化见 `TelemetryText.kt`（`round1` / `round2` / `round3`）。 */

/**
 * 星尘状态日志间隔（秒）。
 *
 * 2 s：自动飞行时间表每段只有 2–3 s，这个间隔刚好每段打一行；
 * 再密就只是重复同一组数字。
 */
private const val STAR_DUST_LOG_INTERVAL_SECONDS = 2f

/**
 * 残转轴取证：船体角速度低于此值（rad/s）视为静止，不打印点积。
 *
 * 与星尘场残余转动归零的量级同档；再小的角速度人眼读不出方向感，
 * 日志写成"静止"比打出一个噪声点积更清楚。
 */
private const val RESIDUAL_AXIS_OMEGA_EPSILON = 1e-4f

/**
 * 残转轴 / 期望轴模长平方低于此值视为零向量（点积判据不适用）。
 *
 * 1e-12 ≈ 分量 1e-6 的平方，远小于单位轴的浮点误差。
 */
private const val RESIDUAL_AXIS_LENGTH_SQ_EPSILON = 1e-12f

/**
 * 1 天文单位 = 多少米。
 *
 * 由 `SurfaceProximity.KM_PER_AU`（149,597,870.7 km，IAU 2012 定义值）派生，
 * 不在两处各写一个 1.496e11 —— 一旦两处不同，T2 的纹素地距会悄悄偏 0.1%。
 */
private const val METERS_PER_AU = SurfaceProximity.KM_PER_AU * 1_000.0

/**
 * `target angle` 的「离地」读数上限（米，离平均球面）。
 *
 * 1 000 km = 1 000 000 m：超过它就不是"贴地"了，报离地只是噪声（百 AU 处是 1.4e13 m）。
 * 同时也是**是否去取地形场**的判据 —— `terrainFieldOf` 会为整颗行星建高度场，
 * 深空里每次 `target angle` 都建一遍不值得。
 */
private const val NEAR_SURFACE_READOUT_M = 1_000_000.0

/**
 * 平板被"收到视野外"时背板所在的 Stage 坐标（米）。
 *
 * `y = −30 m`：远在房间下方。选"搬远"而不是"缩小 / 摘实体"：
 * - 缩小到 0 会在某些渲染实现里退化成退化矩阵（NaN 法线），不值得试；
 * - 摘实体之后面板什么时候被平台重建不可控（见 [com.spacetraveler.debug.command.DebugCommand.SetTabletVisible]）；
 * - 搬远只改一个 `TransformComponent`，可逆且不影响 Compose 树。
 */
private val TABLET_PARKED_POSITION_M = Vector3(0f, -30f, 0f)

/**
 * 操作面输入日志的间隔（秒）。
 *
 * 0.5 s：拖拽时人眼需要看到"滑到一半 ⇒ 轴值约 0.3"这种中间值，
 * 2 s 太稀会只抓到端点；更密则日志刷屏（`input swipe` 一次只有几帧）。
 */
private const val INPUT_LOG_INTERVAL_SECONDS = 0.5f

/**
 * 头姿调试日志的间隔（秒）。
 *
 * 1 s：转视角时"forward 是否跟着变"要在一次拖动里就能看出变化，2 s 会漏掉快速转头；
 * 更密没有额外信息（头姿是平滑量，不是逐帧事件）。
 */
private const val HMD_TRACKING_LOG_INTERVAL_S = 1f

/**
 * 跃迁倒计时日志的间隔（秒）。
 *
 * 1 s：倒计时窗口只有 10 s，1 s 一行正好能数出"10、9、8…"；
 * 0.5 s 会打出 20 行重复信息，2 s 又看不出还剩几秒。
 */
private const val WARP_COUNTDOWN_LOG_INTERVAL_SECONDS = 1f

/**
 * 边沿触发的阈值：任一轴变化超过这个量就立刻记一行。
 *
 * 0.05 ≈ 满行程的 5%。低于它的是死区边缘的抖动，记下来只会淹没真正的拖拽。
 */
private const val INPUT_LOG_CHANGE_THRESHOLD = 0.05f

/**
 * 窗外侧导航球的"宇宙世界附加层"：见 `NavPortalDecorator.kt` 的 `navPortalDecorator`。
 */

/**
 * `RealPortholeUniverse` 的实现见 `StarPortholeUniverse.kt`。
 */

/**
 * [DEBUG_APPROACH_DEMO] 的状态机阶段。
 *
 * 顺序固定为"等开场 → 退到远点并停一会 → 走抵近 → 打完读数就停"：
 * 中间那 0.5 s 是为了让"远点的张角确实比到站小"在日志里看得出来，
 * 否则两组数字会挤在同一帧。
 */
private const val APPROACH_DEMO_WAIT = 0

/** 远点保持阶段。 */
private const val APPROACH_DEMO_HOLD_FAR = 1

/** 抵近进行中（按间隔打读数）。 */
private const val APPROACH_DEMO_WATCH = 2

/** 演示结束。 */
private const val APPROACH_DEMO_DONE = 3

/** 开场多少秒后开始演示：与星空演示错开，避免两批日志混在一起。 */
private const val APPROACH_DEMO_DELAY_SECONDS = 6f

/** 远点保持多久（秒）：足以让日志里出现一次"距≈286 m、半角≈0.7°"。 */
private const val APPROACH_DEMO_FAR_HOLD_SECONDS = 0.5f

/**
 * 读数间隔（秒）。
 *
 * 0.2 s：1.4 s 的动画能采到 7 个点，足以判断"距离单调下降、光球局部坐标在动"，
 * 又不会把日志刷成一片。
 */
private const val APPROACH_DEMO_LOG_INTERVAL_SECONDS = 0.2f

private const val TAG_EDITOR_HOST = "SpaceTraveler"

/**
 * 起飞退层交接：T2 窗面覆盖度达到这个值才允许收地形。
 *
 * 0.98 而不是 1.0：`CrossBandFade` 的斜坡是逐帧加步长，最后一帧可能停在 0.999x；
 * 0.98 与"肉眼无法分辨"同一档，又不会因为浮点表示永远等不到而拖到超时。
 * 见 `PortholeEditorHost.terrainExitHandoverSinceNanos`。
 */
private const val TERRAIN_EXIT_COVERAGE = 0.98f

/**
 * 起飞退层交接的最长等待（秒）。
 *
 * 3 s 的依据：CPU 窗面首帧光栅实测 800–919 ms（`showSurfaceView` 注释），
 * 低于 1 m 足迹时还要退回 CPU 128×59 光栅；3 s 给到 3 倍余量。
 * 超过它就说明**窗面根本起不来**（贴图失败 / 无窗 / GPU 材质加载失败）——
 * 那时必须收掉地形，否则会一直停在"旧层背板 + 没有新层"的状态。
 */
private const val TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS = 3.0

/**
 * 地形途径的**探针点**：`(名字, 纬度°, 经度°)`。
 *
 * 取这三个是因为它们的真实高程差异极大且在真实地球上位置明确：
 * 撒哈拉（23N, 10E）沙丘约 +300 m、太平洋（0, −140）洋底约 −4 000 m、
 * 珠峰（28N, 87E）+8 800 m。程序化地形不可能凑巧复现这三者的关系，
 * 所以这行日志是"真实高程真的接进几何"的取证判据
 * （见 `docs/changes/2026-11-20-terrain-relief-pathway.md` §4）。
 */
private val TERRAIN_PROBE_POINTS: List<Triple<String, Double, Double>> =
    listOf(
        Triple("撒哈拉", 23.0, 10.0),
        Triple("太平洋", 0.0, -140.0),
        Triple("珠峰", 28.0, 87.0),
    )

/**
 * `[地形颜色]` 探针的采样足迹（米）。
 *
 * 取 10 km，与高程图一个纹素的量级一致（Terrarium 2048 宽 ≈ 19.6 km/纹素，取 10 km 会落到
 * 第一级或第二级 mip）。更小会取到 0.18° 的细节 —— 那是"看一眼某个像素"，不是"这一带什么颜色"；
 * 更大则一片大洲一个色，撒哈拉与太平洋都可能被平均到相邻的色。
 */
private const val ALBEDO_PROBE_FOOTPRINT_M: Double = 10_000.0

/**
 * 切片 F 组合根开关：T3 地形块的片元着色器材质路径（bundle 内全路径）。
 *
 * `null` = 顶点色路径（`UnlitMaterial`，降级用）；非 `null` = 片元路径
 * （`terrainChunk.glsl`：Lambert + 距离雾 + 色板 + 反照率细节 + 微法线，逐像素现算）。
 * 只在这里切（`gpu-dual-path.mdc`：组合根唯一的开关）。
 *
 * **默认值 = 片元路径**：硬约束 2（R-T3-2）要求地形块的材质是 `ShaderGraphMaterial`，
 * 顶点色 `UnlitMaterial` 只作为"bundle 加载失败 / setParameter 全失败"时的降级保留。
 * 2026-11-17 模拟器出图验证（见 KB 06 §4.0.4.3）。
 */
internal val TERRAIN_CHUNK_SHADER_PATH: String? =
    "TerrainChunkScene/Root/TerrainChunk/TerrainChunkMaterial"

/**
 * 当前生效的**近域分带几何**：见 `SurfaceBandGeometry.kt`。
 */

/**
 * 一帧判档用的头姿采样：见 `ActivityPoseSample.kt`。
 */


