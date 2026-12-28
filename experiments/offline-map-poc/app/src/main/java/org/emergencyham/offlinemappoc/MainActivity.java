package org.emergencyham.offlinemappoc;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Insets;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.maplibre.android.MapLibre;
import org.maplibre.android.annotations.MarkerOptions;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;

import java.io.File;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int PICK_MAP = 1;
    private static final LatLng GATEWAY = new LatLng(40.217, -74.742);
    private static final LatLng PARTICIPANT = new LatLng(40.230, -74.725);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private MapView mapView;
    private MapLibreMap map;
    private TextView status;
    private File mapFile;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MapLibre.getInstance(this);
        mapFile = new File(getFilesDir(), "region.pmtiles");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        if (Build.VERSION.SDK_INT >= 35) {
            layout.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        TextView heading = new TextView(this);
        heading.setText("OFFLINE EXPERIMENT: simulated positions; no radio or GPS");
        layout.addView(heading);
        Button importButton = new Button(this);
        importButton.setText("Import Protomaps PMTiles");
        importButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, PICK_MAP);
        });
        layout.addView(importButton);
        status = new TextView(this);
        layout.addView(status);
        mapView = new MapView(this);
        layout.addView(mapView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        float[] distance = new float[3];
        Location.distanceBetween(GATEWAY.getLatitude(), GATEWAY.getLongitude(),
                PARTICIPANT.getLatitude(), PARTICIPANT.getLongitude(), distance);
        TextView footer = new TextView(this);
        footer.setText(String.format(Locale.US,
                "Simulated participant: %.2f km, %.0f° from gateway\n"
                        + "© OpenStreetMap contributors; Natural Earth\n"
                        + "Experimental style: roads and water only, no map labels.",
                distance[0] / 1000, (distance[1] + 360) % 360));
        layout.addView(footer);
        setContentView(layout);
        if (Build.VERSION.SDK_INT >= 35) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(appearance, appearance);
            }
        }
        mapView.onCreate(savedInstanceState);
        mapView.getMapAsync(ready -> {
            map = ready;
            map.setCameraPosition(new CameraPosition.Builder().target(GATEWAY).zoom(10).build());
            showMap();
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_MAP || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri selected = data.getData();
        status.setText("Importing map; please wait.");
        executor.execute(() -> {
            File temporary = new File(getFilesDir(), "region-import.tmp");
            try (InputStream input = getContentResolver().openInputStream(selected)) {
                if (input == null) {
                    throw new IOException("The selected document could not be opened.");
                }
                Files.copy(input, temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
                byte[] header = new byte[8];
                try (DataInputStream check = new DataInputStream(Files.newInputStream(temporary.toPath()))) {
                    check.readFully(header);
                    if (!new String(header, 0, 7, java.nio.charset.StandardCharsets.US_ASCII).equals("PMTiles")
                            || header[7] != 3) {
                        throw new IOException("Not a PMTiles version 3 archive.");
                    }
                }
                Files.move(temporary.toPath(), mapFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                runOnUiThread(() -> {
                    if (!isDestroyed()) showMap();
                });
            } catch (IOException | SecurityException error) {
                boolean removed = !temporary.exists() || temporary.delete();
                runOnUiThread(() -> {
                    if (!isDestroyed()) {
                        status.setText("Import failed: " + error.getMessage()
                                + (removed ? "" : " Temporary file could not be removed."));
                    }
                });
            }
        });
    }

    private void showMap() {
        if (map == null) return;
        String source = mapFile.isFile()
                ? "\"sources\":{\"region\":{\"type\":\"vector\",\"url\":\"pmtiles://"
                    + Uri.fromFile(mapFile) + "\"}},"
                : "\"sources\":{},";
        String layers = mapFile.isFile()
                ? ",{\"id\":\"landuse\",\"type\":\"fill\",\"source\":\"region\","
                    + "\"source-layer\":\"landuse\",\"paint\":{\"fill-color\":\"#dbe8cd\",\"fill-opacity\":0.6}}"
                    + ",{\"id\":\"water\",\"type\":\"fill\",\"source\":\"region\","
                    + "\"source-layer\":\"water\",\"paint\":{\"fill-color\":\"#a7cfe8\"}}"
                    + ",{\"id\":\"roads\",\"type\":\"line\",\"source\":\"region\","
                    + "\"source-layer\":\"roads\",\"paint\":{\"line-color\":\"#786e62\",\"line-width\":1}}"
                : "";
        String style = "{\"version\":8," + source
                + "\"layers\":[{\"id\":\"background\",\"type\":\"background\","
                + "\"paint\":{\"background-color\":\"#f3efe3\"}}" + layers + "]}";
        map.setStyle(new Style.Builder().fromJson(style), loaded -> {
            map.addMarker(new MarkerOptions().position(GATEWAY).title("Simulated gateway"));
            map.addMarker(new MarkerOptions().position(PARTICIPANT).title("Simulated participant"));
            status.setText(mapFile.isFile()
                    ? "Imported archive loaded; rendering and coverage require visual verification."
                    : "No map imported. Only simulated markers are shown.");
        });
    }

    @Override protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override protected void onPause() { mapView.onPause(); super.onPause(); }
    @Override protected void onStop() { mapView.onStop(); super.onStop(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
    @Override protected void onDestroy() {
        executor.shutdownNow();
        mapView.onDestroy();
        super.onDestroy();
    }
}
