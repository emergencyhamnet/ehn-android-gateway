# Proposed Development: Offline Participant Mapping

Status: **Architecture approved in principle; isolated proof of concept evaluated.**
MapLibre Native and PMTiles are recommended candidates, not an approved main-app
dependency or final library/format selection. This is a companion to the
[participant position proposal](POSITION_DEVELOPMENT_PROPOSAL.md); initial passive
APRS collection is implemented, while position actions remain future work.

## 1. Objective and scope

Add a simple Map tab to the standalone EHN Android Gateway. Once an operator has
installed a suitable map region, viewing that map and authorized participant
positions must work without internet, cellular service, a cloud account, or an EHN
Basestation. Internet may optionally be used beforehand to obtain a map package;
local import must remain a practical alternative.

Initial mapping should provide:

- the gateway phone's available GPS position and authorized registered
  participants' last known positions;
- directory names, originating radio transports, receipt and fix ages where known,
  and clearly visible stale/unknown indicators;
- marker updates when the common position service accepts observations;
- pan, zoom, center on the gateway, fit visible participants, and participant
  selection leading to contact information and the existing message composer;
- a useful coordinate list and map-area fallback when no suitable background map
  is installed.

The map displays observations, not proof of a person's present location. It is
an aid to operators, not a navigation system or a sole safety-critical display.
Navigation, routing, address search and historical movement trails are outside
the initial scope.

## 2. Relationship to the position development

```text
Radio adapters ---> Common position service ---> Existing Room position store
                             |                           |
                             +--> Position rules         +--> Map and contact views

Local map package --------------------------------------> Map view
```

- Position permissions, identity association, observation validity, freshness and
  action rules belong to the common service. The map is a consumer; it must not
  implement a second participant-position database or its own radio receiver.
- Map-package files and their management metadata are separate from participant
  positions. They must not duplicate the position store.
- The map can show authorized stored positions from previously active gateways.
  Label each source and age and clearly distinguish historical observations from
  the one currently connected radio gateway. The Android app operates only one
  radio gateway at a time.
- Apply current participant permission and contact status when displaying existing
  markers. A revoked or disabled participant must not remain visible because a map
  screen cached an old marker; updates and deletions must propagate to the view.
- Preserve the position proposal's transport rules, including the Meshtastic EHN
  group-channel restriction. A map is not permission to collect additional data.
- Opening or closing the map must not start a participant request, transmit RF,
  enable position sharing, or interrupt collection, rule evaluation or messaging.
  The map should use the existing phone-position state and permission flow rather
  than silently enabling new GPS acquisition or background tracking.

## 3. Mapping library evaluation

| Candidate | Strengths | Questions and impact |
| --- | --- | --- |
| MapLibre Native with MapLibre Compose | Vector maps; Compose-oriented UI; documented local resources and offline packs; Android Native documents local PMTiles. | Compose's API is marked beta/unstable. Verify the chosen Compose runtime and native versions, local PMTiles support, GPU use, offline resources and compatibility with our existing Kotlin/Compose build. |
| MapLibre Native in an Android view | Same underlying map family; a possible alternative if the Compose wrapper blocks required functionality. | Needs a Compose view wrapper and explicit Android lifecycle management; compare complexity and performance. |
| Mapsforge | Local vector `.map` files and offline rendering are central to its design. | Different file format and XML themes; requires Android-view integration and review of LGPL and third-party licence obligations. Compare actual offline usability and performance. |

MapLibre Native is BSD-2-Clause and MapLibre Compose is BSD-3-Clause; Mapsforge
is LGPL. Review the exact versions and all transitive components, styles, fonts,
icons and data licences before distribution. These labels alone do not establish
complete compliance.

Our app currently uses Compose and Android API 29 or newer. Do not assume a
candidate's current versions integrate with our build or will perform acceptably
on older supported phones. Test the actual selected versions and devices first.

### Meshtastic comparison

The official Meshtastic Android app provides useful prior art, but its variants
are different. In its
[v2.8.5 build configuration](https://github.com/meshtastic/Meshtastic-Android/blob/v2.8.5/androidApp/build.gradle.kts),
the Google flavor uses Google Maps and the F-Droid flavor uses MapLibre. Its
F-Droid variant has MapLibre offline-pack support and can import local MBTiles.
The Google flavor also implements an offline basemap based on
[Protomaps regional extraction](https://github.com/meshtastic/Meshtastic-Android/blob/v2.8.5/androidApp/src/google/kotlin/org/meshtastic/app/map/offline/pmtiles/PmTilesDailyBuild.kt).

The F-Droid MapLibre approach is a particularly useful reference for our
independent, offline-first app. Examine the user experience and public interfaces,
but do not copy Meshtastic application code without separately reviewing its GPL
licence and EHN's distribution requirements. Meshtastic's choices do not establish
that a provider permits EHN to use or redistribute its data.

### PMTiles and offline packs

[MapLibre Android documents](https://maplibre.org/maplibre-native/android/examples/data/PMTiles/)
local PMTiles sources starting with Android SDK 11.7.0. It also says PMTiles
sources do **not** support offline-pack downloads or caching. A local PMTiles
archive therefore needs its own package import/download and lifecycle management;
it cannot simply be treated as a MapLibre offline pack. Verify local PMTiles
support in the exact Native/Compose combination selected for the prototype.

[MapLibre Compose offline packs](https://maplibre.org/maplibre-compose/offline/)
are a separate option for permitted style/tile sources. Their documentation says
downloads stop when the app closes and remain paused on the next launch until
resumed. They need a compatible, authorized provider and do not by themselves
solve regional PMTiles distribution.

### Evaluation result and recommendation

Recommend continuing evaluation of **MapLibre Native Android directly**, with
either a local **Protomaps-schema PMTiles v3 vector archive** or a pre-rendered
raster archive as the tile component of a future versioned offline package.
Only the vector option has been tested. A Compose `AndroidView` wrapper and
explicit lifecycle management will be needed in the main app; that integration
has not been tested.
MapLibre Compose remains an option, but is marked beta/unstable and has not been
tested here. Mapsforge remains a viable alternative with offline `.map` data
and XML themes; it has not been benchmarked against MapLibre, and the two
formats/styles are not interchangeable. Do not select either permanently until
the missing tests below are reviewed.

The independent [offline-map experiment](experiments/offline-map-poc/README.md)
uses MapLibre Native Android 13.8.0 with a locally generated style and simulated
Trenton positions. On an Android 16 x86_64 emulator with airplane mode on and
Wi-Fi off, the Android document picker imported a local 10-mile, zoom-14 archive
into app-private storage. Roads, water, land and two markers visibly rendered;
pan and double-tap zoom changed the view. A force-stop/relaunch restored the map.
A plainly invalid file was rejected with an error, and the previous archive
remained available after restart. A local distance/bearing calculation displayed
2.04 km and 45 degrees for the simulated points. This is **not** a test of real
participant positions, radio traffic, a phone restart, or a full offline package.

The merged experiment manifest has no Internet, fine-location or coarse-location
permission. It does contain `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, and a
private dynamic-receiver permission introduced by dependencies; assess their
necessity before distribution. The test style has no text labels, fonts or icon
bundle; the archive-loaded message is not proof of complete coverage or
rendering. The prototype only checks the PMTiles magic/version on import, not
full integrity, schema, bounds, resource completeness, or hostile input.
Deprecated MapLibre marker APIs were used for the experiment and need review.

**Measured emulator-only snapshots:** after loading the archive, three cold
activity launches reported 1,192, 1,199 and 1,039 ms; the minimal no-map
comparison reported 750, 710 and 817 ms. `dumpsys meminfo` after the last launch
reported 121,395 KiB PSS for the map and 37,495 KiB for the baseline. The map
debug APK used for this comparison measured 58,474,636 bytes and the baseline
2,441,290 bytes. These are
small-sample observations on one emulator, not performance or APK estimates for
the real gateway: the baseline is a minimal separate app, the debug map APK
contains multiple native ABIs and unstripped libraries, and device state varies.
The frame counter reported zero frames, so no frame-rate result is claimed.
Older-phone startup, frame time, peak memory, battery, release/ABI-specific APK
impact, and behavior under active gateway workload are unmeasured.

### Pre-rendered maps and T-Deck compatibility

For a relatively small operating area, also evaluate pre-rendered **raster**
maps. Road names and building outlines can be drawn into the map images during
preparation, provided the source contains them at the chosen zoom levels.
Viewing those labels would not require separate map fonts or glyph downloads.
Participant markers and other overlays remain separate, dynamic app data; the
common position service and its permissions remain unchanged. Attribution and
licence information must still be available offline.

The [Meshtastic UI map instructions](https://github.com/meshtastic/device-ui/tree/master/maps)
describe locally prepared 256 x 256 PNG tiles on the LilyGO T-Deck's SD card.
Meshtastic UI 2.8.1 and later can also read PNG raster tiles packaged in a
PMTiles archive. MapLibre documents raster PMTiles support, so importing a
compatible T-Deck archive is a useful candidate for a future isolated test.
This is **not yet verified**: the existing prototype imports Protomaps vector
data and its style cannot directly render a raster archive. PMTiles is a
container; matching its extension alone does not establish tile-type, style,
coverage or version compatibility.

Compared with vector maps, pre-rendered images fix the appearance, labels and
language when prepared, and individual features cannot be restyled or queried
as vector features. High-detail tiles can consume substantially more space as
coverage and zoom levels increase. The measured sizes below are for **vector
archives only**; raster storage, import space and rendering performance have
not been measured. Do not assume unlimited free storage, even if a small region
is expected to fit.

If mapping development resumes, compare a permitted regional raster package
with the existing vector archive at similar geographic coverage and usable
street/building detail. Measure download or preparation size, installed and
temporary space, older-device startup and pan/zoom behavior; test labels,
markers, bounds and missing zooms offline. Investigate selecting a prepared
package from an SD card or other document-provider location, while preserving
the app's no-Internet-permission objective. Confirm the source's terms for
offline download and redistribution; a community map server or published
package is not automatically an approved EHN source. Unlike Meshtastic UI's
optional Wi-Fi fallback, EHN must not silently fetch missing tiles online.

### Map size measurements

The following are actual compressed **tile archive** sizes in decimal MB
(1 MB = 1,000,000 bytes), not a complete styled package or installed-space
estimate. We extracted Protomaps daily build `20261216` (basemap 4.15.2; OSM
replication timestamp `2026-12-16T04:00:00Z`) with `pmtiles` 1.31.2. The squares
are approximate geographic bounds centered on Trenton; New Jersey is a bounding
rectangle that also includes neighboring areas, not a state polygon. Tile
coverage includes boundary tiles. Zooms begin at 0; higher maximum zoom includes
more street-level tile detail, but a working style determines what is visible.
Different geography, source date/schema and zoom selection change the result.

| Region | Zoom 0-12 | Zoom 0-14 | Zoom 0-15 |
| --- | ---: | ---: | ---: |
| 10 x 10 miles | 1.99 MB | 4.06 MB | 7.69 MB |
| 25 x 25 miles | 5.01 MB | 13.24 MB | 24.49 MB |
| 50 x 50 miles | 11.59 MB | 43.81 MB | 99.48 MB |
| New Jersey bounding box | 35.57 MB | 153.88 MB | 349.98 MB |

These are only one dataset and one zoom-coverage comparison; alternate feature
selection, a complete labelled style, fonts/icons and density outside this
region have not been measured. Allow extra device storage for those resources,
the source document, import copy, and both old and new maps during an update.
Rendering and completeness must be checked at representative positions and zooms.

### External map preparation

An operator or radio club could use the open-source
[PMTiles CLI](https://docs.protomaps.com/pmtiles/cli) on a computer to extract
an authorized local or remote source, verify it, and transfer it by USB, SD card
or another local method for document-picker import. For example, with a
permitted local Protomaps archive and the CLI installed:

```powershell
pmtiles extract .\source.pmtiles .\trenton.pmtiles --bbox=-74.836897,40.144536,-74.647103,40.289464 --maxzoom=14
pmtiles show .\trenton.pmtiles
pmtiles verify .\trenton.pmtiles
```

The CLI also supports a GeoJSON region, which could avoid much of the surrounding
area for a state-shaped map. A future wrapper could help select bounds, choose
zoom levels, show estimates, check source terms, and assemble a versioned package
with local style, glyphs, icons, source/coverage/date metadata, attribution and
checksums. No such EHN preparation utility or complete package exists yet.
`pmtiles verify` checks archive structure, not the geographical accuracy,
legality, offline styles, or authenticity of the data. A checksum distributed
without a trusted channel does not authenticate the package.

The Protomaps project documents regional extraction, but discourages hotlinking;
review its current access and redistribution arrangements before relying on its
downloads for a club or app distribution. Its basemap is distributed as an ODbL
produced work with OSM attribution; verify current obligations and rights for
the exact data, Natural Earth material, renderer, style, fonts and icons.
Neither this experiment nor an ODbL label grants permission to use another
provider's servers for bulk downloads. Avoid EHN hosting commitments. Import
does not require the main app to add Internet permission; in-app downloading is
a separately approved future option.

## 4. Map data, licences and distribution

Evaluate OpenStreetMap-based regional vector maps with local styling and
pre-rendered raster maps, subject to source and licence verification. Evaluate
two preparation paths:

1. **Prepared regional package:** obtain or produce a compatible region and
   import it locally. This is the preferred first proof of concept and permits
   offline transfer without an EHN-hosted service.
2. **Optional in-app regional download:** select a region from an approved
   catalogue and download a prepared package. This requires a sustainable
   provider or EHN-managed distribution arrangement; it is not required for
   the map to operate after installation.

[Protomaps basemaps](https://docs.protomaps.com/basemaps/downloads) document
regional PMTiles extraction and OSM-based data, but discourage hotlinking their
builds. [Geofabrik](https://download.geofabrik.de/) provides OSM extracts that
would require further processing into a renderer-compatible map. The
[Mapsforge download server](https://download.mapsforge.org/) offers prepared
`.map` files but explicitly says it is not suitable for mass downloads. These
are candidates for investigation, not approved app backends or guarantees of
redistribution permission.

The standard `tile.openstreetmap.org` service
[prohibits offline prefetch/bulk downloads](https://operations.osmfoundation.org/policies/tiles/);
do not use it to populate downloadable regions. Review the exact source's
download, storage and distribution terms separately from the map data licence.
Provide visible OpenStreetMap and other required attribution and make the relevant
licence information available offline. Review ODbL and any additional data,
style, font, icon and dependency conditions before shipping.

Do not require a commercial subscription, API key, account or third-party
runtime service to display an installed map. Map data may be out of date; display
its preparation date where known and do not imply that roads or conditions have
been verified.

## 5. Offline package management

Each usable region must include, or reference locally installed copies of:

- geographic coverage and available zoom levels;
- vector/raster tiles compatible with the selected renderer and style;
- complete style, required fonts/glyphs, icons and attribution;
- package version, source, applicable licence information and data date;
- size and an integrity check appropriate to the distribution method.

Define a concrete, versioned package format during evaluation. PMTiles alone
is a tile archive, not necessarily a complete styled offline map. The app should:

- import a prepared region through Android's document picker, showing size,
  free-space requirements, progress and errors;
- optionally download a selected region with clear progress, pause/resume and
  cancellation, subject to the selected source's terms and network availability;
- list installed regions, coverage, zooms, age, size and readiness;
- verify expected package files and integrity, then test declared coverage,
  styles, fonts and icons offline before reporting **ready**;
- update safely without destroying the previous working map if interrupted,
  invalid or out of space; allow deletion with confirmation.

Completeness must be qualified: a valid archive or checksum alone does not prove
every road exists, every glyph is available, or all geographic detail is current.
Show missing/unsupported regions, zoom levels and resources explicitly; do not
silently fetch them from the network while a map is being viewed.

Use bounded input validation and app-private storage where practical. Allow
sufficient space for copying/importing and for both old and new packages during
an update. Handle corrupt or incomplete files, storage removal, process death,
and insufficient space without affecting the position database or gateway.
An integrity hash detects corruption only when its expected value comes from a
trusted source; it does not by itself authenticate an arbitrary imported file.

## 6. Proposed operator workflow

1. Before deployment, open **Map > Manage maps** and import a prepared region or
   explicitly select an available region for download. Review coverage, size
   and source, and wait for the app to report the verified offline status.
2. Open **Map** to see the region. Use **Center on gateway** when an appropriately
   permitted phone fix is available, or pan to the area manually.
3. Authorized contacts with stored observations appear with names and radio
   sources. Selecting a marker shows coordinates, receipt time, fix time or
   **unknown**, available precision, and contact/message actions.
4. If no map covers the selected area, show the position list and coordinates
   and a clear **No offline map installed for this area** message. A plain
   coordinate/grid view with markers is desirable if supported by the selected
   renderer; it must not fabricate roads or geographic details.
5. To update or remove a region, use **Manage maps**. The previously working
   package remains available until an update has completed and passed validation.

Keep ordinary controls simple. Detailed download, storage and display options
belong under an advanced section. Position sharing and its permissions remain
separate contact/gateway settings; merely showing a map is not consent to collect
or transmit a location.

Consider distance and bearing from the available gateway fix to a selected
participant, coordinate-format choices, transport/staleness filters, uncertainty
display where supported, and fit-all for visible participants and operational
areas. Distance and bearing must remain available without a background map and
must clearly indicate the age and uncertainty of both positions.

## 7. Position rules and map overlays

After the common position-rule increment is implemented and validated, consider:

- showing named operational areas, geofence boundaries and outer approach radii;
- selecting a coordinate on the map to create or edit an area;
- associating an existing rule with a named area;
- showing boundary sizes and units, including uncertainty/precision where known.

The shared rule engine, not the map, decides movement and boundary transitions.
Closing the Map tab cannot pause rules or messages. Editing an area must use the
position proposal's rule re-baselining and safety semantics; changing a boundary
must not invent an entry/exit event.

## 8. Privacy, reliability and impact

- Participant positions stay local. Do not upload coordinates, marker details,
  contact names or map camera state to map-data providers or analytics.
- Configure and verify the renderer so styles, tiles, glyphs and icons used during
  ordinary map viewing are local-only; unexpected remote references must fail
  visibly instead of silently contacting a server. Avoid bundling online default
  styles as an offline fallback.
- An optional download can reveal the chosen region and the device's IP address
  to its host. Explain this before downloading; local import avoids that request.
- The current app manifest does not declare internet permission. An in-app
  download implementation would require a deliberate permission, merged-manifest
  and privacy review; verify library dependencies do not introduce unexpected
  networking. Map rendering must still work with networking disabled.
- Rendering and package work can consume CPU, GPU, RAM, battery and storage.
  Package work must run away from UI/radio-critical paths, with bounded resource
  use. Map lifecycle, backgrounding and failures must not stop gateway services.
- Show freshness and precision honestly. A newly received packet with unknown
  acquisition time does not establish a fresh fix. Do not render more precision
  than the data supports or suggest an exact boundary crossing.
- Existing position/log retention and deletion policies still apply. Review
  marker caches, screenshots, notifications and logs for location exposure.

## 9. Development sequence and decision gates

The approved position sequence remains authoritative: complete and validate each
position increment before starting the next. The isolated mapping experiment was
separately authorized; main-app mapping integration requires further approval and
must not delay the common position foundation or passive collection.

1. **Evaluate libraries and sources:** compare MapLibre Native/Compose and
   Mapsforge against offline needs, build compatibility, licensing, provider terms,
   resource requirements and older-device performance. The initial evaluation
   and conditional recommendation are above; hardware comparison is outstanding.
2. **Offline proof of concept:** the separately authorized isolated emulator
   experiment is complete for the limited checks above. Before integration,
   compare vector maps with a compatible regional raster PMTiles package and
   verify labelled map detail, any required offline fonts/icons, package
   integrity and map actions offline. Measure package and temporary storage,
   APK size, memory, startup, frame performance and battery on representative
   older hardware. Compare Mapsforge if MapLibre fails agreed requirements or
   a trade-off remains unresolved.
3. **Common position integration:** after the foundation and passive collection
   are implemented and validated, consume their authorized position updates and
   display source, freshness and current/previous gateway status.
4. **Map management and participant interaction:** add reliable import, listing,
   update/delete, completeness reporting and existing contact/message entry
   points. Add a download catalogue only after identifying an authorized,
   sustainable source.
5. **Area overlays and editing:** after the position rules exist, add visualization
   and map-assisted configuration without moving evaluation into the map.

Complete and validate each mapping increment before introducing the next. Do not
introduce navigation, route planning, address search or movement history as part
of these initial increments.

## 10. Acceptance tests and open decisions

Before calling a mapping increment ready:

- With internet and cellular disabled and the required USB radio still connected,
  render an installed region and receive authorized radio updates; verify no map
  network requests and no RF caused by opening or closing the map.
- Restart the app and phone and confirm the map survives, participants remain
  correctly associated, and stale/fix-time-unknown states remain accurate.
- Test missing region, missing fonts/icons, unsupported zoom, corrupt package,
  interrupted update/import, low storage and no phone GPS; positions and existing
  messaging must remain usable with clear errors.
- Verify markers disappear or update after permission revocation, deletion and
  accepted new positions; show previous-gateway reports without implying concurrent
  radio reception. Test selection and message composition without automatic sends.
- Exercise map open/close, backgrounding and large marker counts while messages
  arrive. Measure resource use against the app without the map and agree device
  performance budgets before release.
- Verify visible attribution, offline licence access and source permissions, and
  inspect the final dependency and merged-manifest licence/networking impact.

Use simulated data first. Live radio, SMS, location and reconnect tests require
explicit operator approval because a connected node can transmit autonomously
and queued messages may be processed.

Decisions still needed include the final renderer/version, supported region format,
source and hosting terms, offline style/font packaging, realistic storage and
performance budgets, and whether an in-app download catalogue is funded and
approved. No mapping library has been added to the main application.

## References

- [MapLibre Compose overview](https://maplibre.org/maplibre-compose/)
- [MapLibre Compose offline maps](https://maplibre.org/maplibre-compose/offline/)
- [MapLibre Android PMTiles](https://maplibre.org/maplibre-native/android/examples/data/PMTiles/)
- [Mapsforge project](https://github.com/mapsforge/mapsforge)
- [OpenStreetMap copyright and attribution](https://www.openstreetmap.org/copyright)
- [OpenStreetMap tile usage policy](https://operations.osmfoundation.org/policies/tiles/)
- [Protomaps basemap downloads](https://docs.protomaps.com/basemaps/downloads)
- [PMTiles command-line tool](https://docs.protomaps.com/pmtiles/cli)
