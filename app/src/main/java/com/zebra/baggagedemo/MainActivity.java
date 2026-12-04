package com.zebra.baggagedemo;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "AC670_BaggageDemo";

    // DataWedge API Constants
    private static final String PROFILE_NAME = "Baggage_AC670_Demo";
    private static final String DW_ACTION = "com.symbol.datawedge.api.ACTION";
    private static final String DW_SET_CONFIG = "com.symbol.datawedge.api.SET_CONFIG";
    private static final String DW_SWITCH_PROFILE = "com.symbol.datawedge.api.SWITCH_TO_PROFILE";
    private static final String DW_SWITCH_DATACAPTURE = "com.symbol.datawedge.api.SWITCH_DATACAPTURE";
    private static final String INTENT_ACTION = "com.zebra.baggagedemo.ACTION";

    // UI Widgets
    private TextView tvBarcodeData;
    private ImageView ivBagPhoto;
    private Button btnSaveImage;
    private Button btnSoftScan;

    // Captured Data State
    private Bitmap lastCapturedBitmap = null;
    private String lastDecodedBarcode = "UNKNOWN_TAG";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvBarcodeData = findViewById(R.id.tvBarcodeData);
        ivBagPhoto = findViewById(R.id.ivBagPhoto);
        btnSaveImage = findViewById(R.id.btnSaveImage);
        btnSoftScan = findViewById(R.id.btnSoftScan);

        // Step 1: Initialize DataWedge Profile with atomic Scan and Snap configuration
        initializeDataWedgeProfile();

        // Optional Soft Trigger button
        btnSoftScan.setOnClickListener(v -> {
            Intent triggerIntent = new Intent();
            triggerIntent.setAction(DW_ACTION);
            triggerIntent.putExtra("com.symbol.datawedge.api.SOFT_SCAN_TRIGGER", "TOGGLE_SCANNING");
            sendBroadcast(triggerIntent);
        });

        // Save image button handler
        btnSaveImage.setOnClickListener(v -> {
            if (lastCapturedBitmap != null) {
                saveImageToGallery(lastCapturedBitmap, lastDecodedBarcode);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Register broadcast receiver for DataWedge intent output
        IntentFilter filter = new IntentFilter();
        filter.addAction(INTENT_ACTION);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(scanReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(scanReceiver, filter);
        }

        // Switch profile and activate Workflow (Scan and Snap)
        activateScanAndSnapDataCapture();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(scanReceiver);
        } catch (Exception ignored) {}
    }

    /**
     * BroadcastReceiver listening for DataWedge intent delivery
     */
    private final BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            Log.d(TAG, "Broadcast received: action=" + action);

            if (INTENT_ACTION.equals(action)) {
                handleDataWedgeIntent(intent);
            }
        }
    };

    /**
     * Handles Scan and Snap output:
     * Receives barcode decode data and color image simultaneously
     */
    private void handleDataWedgeIntent(Intent intent) {
        boolean dataProcessed = false;

        // Path 1: Check for Scan and Snap / Workflow JSON array
        if (intent.hasExtra("com.symbol.datawedge.data")) {
            String jsonData = intent.getStringExtra("com.symbol.datawedge.data");
            Log.d(TAG, "Scan and Snap JSON data received: " + jsonData);

            if (jsonData != null && !jsonData.isEmpty()) {
                try {
                    JSONArray jsonArray = new JSONArray(jsonData);
                    StringBuilder barcodesBuilder = new StringBuilder();

                    for (int i = 0; i < jsonArray.length(); i++) {
                        JSONObject workflowObj = jsonArray.getJSONObject(i);

                        // 1. Decoded barcode string
                        if (workflowObj.has("string_data")) {
                            String barcodeData = workflowObj.getString("string_data");
                            String symbology = workflowObj.optString("barcodetype", "");
                            if (!barcodeData.isEmpty()) {
                                lastDecodedBarcode = barcodeData;
                                barcodesBuilder.append(barcodeData);
                                if (!symbology.isEmpty()) {
                                    barcodesBuilder.append(" (").append(symbology).append(")");
                                }
                                barcodesBuilder.append("\n");
                            }
                        }
                        // 2. Captured AC670 color photo URI
                        else if (workflowObj.has("uri")) {
                            String uriString = workflowObj.getString("uri");
                            int orientation = workflowObj.optInt("orientation", 0);
                            Bitmap bmp = fetchImageFromDataWedgeUri(uriString, orientation);
                            if (bmp != null) {
                                lastCapturedBitmap = bmp;
                                ivBagPhoto.setImageBitmap(bmp);
                                btnSaveImage.setEnabled(true);
                                dataProcessed = true;
                            }
                        }
                        // 3. Captured AC670 raw byte buffer fallback
                        else if (workflowObj.has("byte_data")) {
                            String base64Data = workflowObj.getString("byte_data");
                            byte[] decodedBytes = Base64.decode(base64Data, Base64.DEFAULT);
                            Bitmap bmp = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.length);
                            if (bmp != null) {
                                lastCapturedBitmap = bmp;
                                ivBagPhoto.setImageBitmap(bmp);
                                btnSaveImage.setEnabled(true);
                                dataProcessed = true;
                            }
                        }
                    }

                    if (barcodesBuilder.length() > 0) {
                        tvBarcodeData.setText("Bag Tag: " + barcodesBuilder.toString().trim());
                        dataProcessed = true;
                    }

                } catch (Exception e) {
                    Log.e(TAG, "Error parsing Scan and Snap JSON", e);
                }
            }
        }

        // Path 2: Check for image payload passed directly via image_data bundle/byte array
        if (intent.hasExtra("com.symbol.datawedge.image_data")) {
            byte[] imageBytes = intent.getByteArrayExtra("com.symbol.datawedge.image_data");
            if (imageBytes != null && imageBytes.length > 0) {
                Bitmap bmp = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length);
                if (bmp != null) {
                    lastCapturedBitmap = bmp;
                    ivBagPhoto.setImageBitmap(bmp);
                    btnSaveImage.setEnabled(true);
                    dataProcessed = true;
                }
            }
        }

        // Path 3: Direct barcode string extra fallback
        if (intent.hasExtra("com.symbol.datawedge.data_string")) {
            String barcode = intent.getStringExtra("com.symbol.datawedge.data_string");
            String symbology = intent.getStringExtra("com.symbol.datawedge.label_type");
            Log.d(TAG, "Barcode extra received: " + barcode + " (" + symbology + ")");

            if (barcode != null && !barcode.isEmpty()) {
                lastDecodedBarcode = barcode;
                tvBarcodeData.setText("Bag Tag: " + barcode + (symbology != null ? " (" + symbology + ")" : ""));
                dataProcessed = true;
            }
        }

        if (dataProcessed) {
            Toast.makeText(this, "Scan and Snap completed!", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Reconstructs full JPEG Bitmap from DataWedge ContentProvider URI chunks
     */
    private Bitmap fetchImageFromDataWedgeUri(String uriString, int orientation) {
        try {
            Cursor cursor = getContentResolver().query(Uri.parse(uriString), null, null, null, null);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();

            if (cursor != null && cursor.moveToFirst()) {
                int dataIdx = cursor.getColumnIndex("raw_data");
                int nextUriIdx = cursor.getColumnIndex("next_data_uri");

                do {
                    baos.write(cursor.getBlob(dataIdx));
                    String nextUri = cursor.getString(nextUriIdx);
                    cursor.close();

                    if (nextUri == null || nextUri.isEmpty()) {
                        break;
                    }
                    cursor = getContentResolver().query(Uri.parse(nextUri), null, null, null, null);
                } while (cursor != null && cursor.moveToFirst());
            }

            byte[] imageBytes = baos.toByteArray();
            Bitmap rawBitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length);

            if (orientation != 0 && rawBitmap != null) {
                Matrix matrix = new Matrix();
                matrix.postRotate(orientation);
                return Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.getWidth(), rawBitmap.getHeight(), matrix, true);
            }
            return rawBitmap;

        } catch (Exception e) {
            Log.e(TAG, "Failed reading image from DataWedge URI", e);
            return null;
        }
    }

    /**
     * Saves the captured color image to the TC701 gallery under Pictures/BaggageScans/
     */
    private void saveImageToGallery(Bitmap bitmap, String bagTagNumber) {
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String filename = "BAG_" + bagTagNumber + "_" + timeStamp + ".jpg";

        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/BaggageScans");

        Uri imageUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (imageUri != null) {
            try (OutputStream out = getContentResolver().openOutputStream(imageUri)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out);
                Toast.makeText(this, "Saved: Pictures/BaggageScans/" + filename, Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Log.e(TAG, "Save failed", e);
                Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    /**
     * Initializes DataWedge Profile in an atomic SET_CONFIG update.
     * Crucially:
     * 1. BARCODE input is explicitly disabled (barcode_input_enabled = "false")
     *    because BARCODE and WORKFLOW input plugins are mutually exclusive in DataWedge.
     * 2. Decoders (I2of5 locked to 10 digits, UPC-A, Code 128, Code 39) are programmed.
     * 3. WORKFLOW input is enabled with selected_workflow_name = "scan_and_snap".
     * 4. INTENT output is enabled with Broadcast delivery.
     */
    private void initializeDataWedgeProfile() {
        // Step 1: Explicitly Create Profile
        Intent createProfileIntent = new Intent();
        createProfileIntent.setAction(DW_ACTION);
        createProfileIntent.putExtra("com.symbol.datawedge.api.CREATE_PROFILE", PROFILE_NAME);
        sendBroadcast(createProfileIntent);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Bundle masterProfileConfig = new Bundle();
            masterProfileConfig.putString("PROFILE_NAME", PROFILE_NAME);
            masterProfileConfig.putString("PROFILE_ENABLED", "true");
            masterProfileConfig.putString("CONFIG_MODE", "UPDATE");

            // Associate with this application package
            Bundle appConfig = new Bundle();
            appConfig.putString("PACKAGE_NAME", getPackageName());
            appConfig.putStringArray("ACTIVITY_LIST", new String[]{"*"});
            masterProfileConfig.putParcelableArray("APP_LIST", new Bundle[]{appConfig});

            ArrayList<Bundle> pluginConfigList = new ArrayList<>();

            // 1. BARCODE Plugin: MUST be disabled so Workflow can be active
            Bundle barcodePlugin = new Bundle();
            barcodePlugin.putString("PLUGIN_NAME", "BARCODE");
            barcodePlugin.putString("RESET_CONFIG", "false");
            Bundle barcodeParams = new Bundle();
            barcodeParams.putString("barcode_input_enabled", "false"); // Critical: Disable Barcode input
            barcodeParams.putString("scanner_selection", "auto");

            // Hardware decoders programmed for the underlying AC670 scan engine
            barcodeParams.putString("decoder_i2of5", "true");
            barcodeParams.putString("decoder_i2of5_length1", "10");
            barcodeParams.putString("decoder_i2of5_length2", "10");
            barcodeParams.putString("decoder_i2of5_check_digit", "0");
            barcodeParams.putString("decoder_upca", "true");
            barcodeParams.putString("decoder_upce0", "true");
            barcodeParams.putString("decoder_ean13", "true");
            barcodeParams.putString("decoder_code128", "true");
            barcodeParams.putString("decoder_code39", "true");
            barcodeParams.putString("illumination_mode", "torch");
            barcodeParams.putString("aim_mode", "on");
            barcodePlugin.putBundle("PARAM_LIST", barcodeParams);
            pluginConfigList.add(barcodePlugin);

            // 2. WORKFLOW Plugin: Enabled with Scan and Snap
            Bundle workflowPlugin = new Bundle();
            workflowPlugin.putString("PLUGIN_NAME", "WORKFLOW");
            workflowPlugin.putString("RESET_CONFIG", "false");
            Bundle workflowParams = new Bundle();
            workflowParams.putString("workflow_input_enabled", "true"); // Critical: Enable Workflow input
            workflowParams.putString("selected_workflow_name", "scan_and_snap"); // Native AC670 Scan and Snap
            workflowParams.putString("workflow_input_source", "1"); // 1 = Imager (AC670)
            workflowPlugin.putBundle("PARAM_LIST", workflowParams);
            pluginConfigList.add(workflowPlugin);

            // 3. INTENT Output Plugin: Broadcast delivery
            Bundle intentPlugin = new Bundle();
            intentPlugin.putString("PLUGIN_NAME", "INTENT");
            intentPlugin.putString("RESET_CONFIG", "false");
            Bundle intentParams = new Bundle();
            intentParams.putString("intent_output_enabled", "true");
            intentParams.putString("intent_action", INTENT_ACTION);
            intentParams.putString("intent_delivery", "2"); // 2 = Broadcast Intent
            intentPlugin.putBundle("PARAM_LIST", intentParams);
            pluginConfigList.add(intentPlugin);

            // 4. KEYSTROKE Output Plugin: Disabled
            Bundle keystrokePlugin = new Bundle();
            keystrokePlugin.putString("PLUGIN_NAME", "KEYSTROKE");
            keystrokePlugin.putString("RESET_CONFIG", "false");
            Bundle keystrokeParams = new Bundle();
            keystrokeParams.putString("keystroke_output_enabled", "false");
            keystrokePlugin.putBundle("PARAM_LIST", keystrokeParams);
            pluginConfigList.add(keystrokePlugin);

            // Commit all plugins atomically
            masterProfileConfig.putParcelableArrayList("PLUGIN_CONFIG", pluginConfigList);
            sendDataWedgeSetConfig(masterProfileConfig);

            // Step 2: Switch to Profile and set active Data Capture to WORKFLOW
            new Handler(Looper.getMainLooper()).postDelayed(this::activateScanAndSnapDataCapture, 200);

        }, 300);
    }

    private void activateScanAndSnapDataCapture() {
        // Switch to the profile
        Intent switchProfileIntent = new Intent();
        switchProfileIntent.setAction(DW_ACTION);
        switchProfileIntent.putExtra(DW_SWITCH_PROFILE, PROFILE_NAME);
        sendBroadcast(switchProfileIntent);

        // Switch runtime data capture engine to WORKFLOW (scan_and_snap)
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent switchDataCaptureIntent = new Intent();
            switchDataCaptureIntent.setAction(DW_ACTION);
            switchDataCaptureIntent.putExtra(DW_SWITCH_DATACAPTURE, "WORKFLOW");

            Bundle switchParams = new Bundle();
            switchParams.putString("workflow_name", "scan_and_snap");
            switchParams.putString("workflow_input_source", "1");
            switchDataCaptureIntent.putExtra("PARAM_LIST", switchParams);

            sendBroadcast(switchDataCaptureIntent);
            Log.d(TAG, "Sent SWITCH_DATACAPTURE to WORKFLOW (scan_and_snap)");
        }, 150);
    }

    private void sendDataWedgeSetConfig(Bundle bundle) {
        Intent i = new Intent();
        i.setAction(DW_ACTION);
        i.putExtra(DW_SET_CONFIG, bundle);
        sendBroadcast(i);
    }
}



