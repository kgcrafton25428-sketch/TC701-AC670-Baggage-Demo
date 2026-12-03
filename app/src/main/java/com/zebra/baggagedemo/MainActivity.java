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
import android.provider.MediaStore;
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

    // DataWedge Profile and Broadcast Action Constants
    private static final String PROFILE_NAME = "Baggage_AC670_Demo";
    private static final String INTENT_ACTION = "com.zebra.baggagedemo.ACTION";
    private static final String INTENT_CATEGORY = "android.intent.category.DEFAULT";

    // UI Widgets
    private TextView tvBarcodeData;
    private ImageView ivBagPhoto;
    private Button btnSaveImage;
    private Button btnSoftScan;

    // Last Captured Results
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

        // Auto-configure the dedicated DataWedge profile for TC701 / AC670
        configureDataWedgeProfile();

        // Optional on-screen button to trigger scanner without hardware button
        btnSoftScan.setOnClickListener(v -> {
            Intent triggerIntent = new Intent();
            triggerIntent.setAction("com.symbol.datawedge.api.ACTION");
            triggerIntent.putExtra("com.symbol.datawedge.api.SOFT_SCAN_TRIGGER", "TOGGLE_SCANNING");
            sendBroadcast(triggerIntent);
        });

        // Save image to Android public Pictures/BaggageScans directory
        btnSaveImage.setOnClickListener(v -> {
            if (lastCapturedBitmap != null) {
                saveImageToGallery(lastCapturedBitmap, lastDecodedBarcode);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter();
        filter.addAction(INTENT_ACTION);
        filter.addCategory(INTENT_CATEGORY);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(scanReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(scanReceiver, filter);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(scanReceiver);
    }

    /**
     * BroadcastReceiver listening for DataWedge intent delivery
     */
    private final BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (INTENT_ACTION.equals(intent.getAction())) {
                handleWorkflowIntent(intent);
            }
        }
    };

    /**
     * Parses the JSON workflow payload returned by Free-Form Image Capture
     */
    private void handleWorkflowIntent(Intent intent) {
        String jsonData = intent.getStringExtra("com.symbol.datawedge.data");
        if (jsonData == null) {
            Log.w(TAG, "Workflow intent received with null com.symbol.datawedge.data");
            return;
        }

        try {
            JSONArray jsonArray = new JSONArray(jsonData);
            StringBuilder barcodesBuilder = new StringBuilder();

            for (int i = 0; i < jsonArray.length(); i++) {
                JSONObject workflowObj = jsonArray.getJSONObject(i);

                // 1. Process decoded barcode string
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
                // 2. Process captured AC670 color photo URI
                else if (workflowObj.has("uri")) {
                    String uriString = workflowObj.getString("uri");
                    int orientation = workflowObj.optInt("orientation", 0);
                    Bitmap bmp = fetchImageFromDataWedgeUri(uriString, orientation);
                    if (bmp != null) {
                        lastCapturedBitmap = bmp;
                        ivBagPhoto.setImageBitmap(bmp);
                        btnSaveImage.setEnabled(true);
                    }
                }
            }

            if (barcodesBuilder.length() > 0) {
                tvBarcodeData.setText("Bag Tag: " + barcodesBuilder.toString().trim());
            } else {
                tvBarcodeData.setText("Bag Tag: (Image captured, no barcode decoded)");
            }

        } catch (Exception e) {
            Log.e(TAG, "Error parsing workflow intent data", e);
            Toast.makeText(this, "Parse error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Reads image byte chunks from DataWedge ContentProvider URI and reconstructs Bitmap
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
            Log.e(TAG, "Failed to fetch image from DataWedge URI", e);
            return null;
        }
    }

    /**
     * Saves the captured color JPEG to Pictures/BaggageScans/ indexed by barcode tag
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
                Log.e(TAG, "Failed saving image to storage", e);
                Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    /**
     * Creates and binds the DataWedge profile to this app using DataWedge SET_CONFIG API
     */
    private void configureDataWedgeProfile() {
        Bundle mainBundle = new Bundle();
        mainBundle.putString("PROFILE_NAME", PROFILE_NAME);
        mainBundle.putString("PROFILE_ENABLED", "true");
        mainBundle.putString("CONFIG_MODE", "CREATE_IF_NOT_EXIST");

        // Associate with this application
        Bundle appConfig = new Bundle();
        appConfig.putString("PACKAGE_NAME", getPackageName());
        appConfig.putStringArray("ACTIVITY_LIST", new String[]{"*"});
        mainBundle.putParcelableArray("APP_LIST", new Bundle[]{appConfig});

        ArrayList<Bundle> pluginConfigList = new ArrayList<>();

        // 1. Configure Barcode Plugin (Enable I2of5 length 10, Illumination, Green Aimer)
        Bundle barcodePlugin = new Bundle();
        barcodePlugin.putString("PLUGIN_NAME", "BARCODE");
        barcodePlugin.putString("RESET_CONFIG", "true");
        Bundle barcodeParams = new Bundle();
        barcodeParams.putString("scanner_selection", "auto");
        barcodeParams.putString("decoder_i2of5", "true");
        barcodeParams.putString("decoder_i2of5_length1", "10");
        barcodeParams.putString("decoder_i2of5_length2", "10");
        barcodeParams.putString("decoder_i2of5_check_digit", "0"); // None
        barcodeParams.putString("illumination_mode", "torch");
        barcodeParams.putString("aim_mode", "on"); // Projects AC670 green aimer
        barcodePlugin.putBundle("PARAM_LIST", barcodeParams);
        pluginConfigList.add(barcodePlugin);

        // 2. Configure Workflow Input Plugin (Free-Form Image Capture via AC670 Imager)
        Bundle workflowPlugin = new Bundle();
        workflowPlugin.putString("PLUGIN_NAME", "WORKFLOW");
        workflowPlugin.putString("RESET_CONFIG", "true");

        Bundle workflowParams = new Bundle();
        workflowParams.putString("workflow_input_enabled", "true");
        workflowParams.putString("selected_workflow_name", "free_form_capture");
        workflowParams.putString("workflow_input_source", "1"); // 1 = Imager (AC670)

        Bundle moduleContainer = new Bundle();
        moduleContainer.putString("module", "BarcodeTrackerModule");
        Bundle moduleParams = new Bundle();
        moduleParams.putString("session_timeout", "15000");
        moduleParams.putString("illumination", "on"); // Turns on AC670 illumination LEDs
        moduleParams.putString("decode_and_highlight_barcodes", "1"); // 1 = Decode and Highlight
        moduleContainer.putBundle("module_params", moduleParams);

        ArrayList<Bundle> workflowParamsList = new ArrayList<>();
        workflowParamsList.add(moduleContainer);
        workflowParams.putParcelableArrayList("workflow_params", workflowParamsList);

        workflowPlugin.putBundle("PARAM_LIST", workflowParams);
        pluginConfigList.add(workflowPlugin);

        // 3. Configure Intent Output Plugin
        Bundle intentPlugin = new Bundle();
        intentPlugin.putString("PLUGIN_NAME", "INTENT");
        intentPlugin.putString("RESET_CONFIG", "true");
        Bundle intentParams = new Bundle();
        intentParams.putString("intent_output_enabled", "true");
        intentParams.putString("intent_action", INTENT_ACTION);
        intentParams.putString("intent_category", INTENT_CATEGORY);
        intentParams.putString("intent_delivery", "2"); // Broadcast Intent
        intentPlugin.putBundle("PARAM_LIST", intentParams);
        pluginConfigList.add(intentPlugin);

        // 4. Disable Keystroke Output Plugin
        Bundle keystrokePlugin = new Bundle();
        keystrokePlugin.putString("PLUGIN_NAME", "KEYSTROKE");
        keystrokePlugin.putString("RESET_CONFIG", "true");
        Bundle keystrokeParams = new Bundle();
        keystrokeParams.putString("keystroke_output_enabled", "false");
        keystrokePlugin.putBundle("PARAM_LIST", keystrokeParams);
        pluginConfigList.add(keystrokePlugin);

        mainBundle.putParcelableArrayList("PLUGIN_CONFIG", pluginConfigList);

        // Send Broadcast to DataWedge
        Intent setConfigIntent = new Intent();
        setConfigIntent.setAction("com.symbol.datawedge.api.ACTION");
        setConfigIntent.putExtra("com.symbol.datawedge.api.SET_CONFIG", mainBundle);
        sendBroadcast(setConfigIntent);
    }
}
