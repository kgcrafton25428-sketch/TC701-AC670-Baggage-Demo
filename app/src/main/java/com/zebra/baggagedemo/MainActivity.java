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
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "AC670_BaggageDemo";

    // DataWedge API Constants
    private static final String PROFILE_NAME = "Baggage_AC670_Demo";
    private static final String DW_ACTION = "com.symbol.datawedge.api.ACTION";
    private static final String DW_PACKAGE = "com.symbol.datawedge";
    private static final String DW_SWITCH_PROFILE = "com.symbol.datawedge.api.SWITCH_TO_PROFILE";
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

        // Create the profile using the sample app's workflow template
        createProfile();

        // Soft Trigger button handler
        btnSoftScan.setOnClickListener(v -> {
            Intent triggerIntent = new Intent();
            triggerIntent.setAction(DW_ACTION);
            triggerIntent.setPackage(DW_PACKAGE);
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

        // Register broadcast receiver with both Action and Default Category
        IntentFilter filter = new IntentFilter();
        filter.addAction(INTENT_ACTION);
        filter.addCategory(Intent.CATEGORY_DEFAULT);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(scanReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(scanReceiver, filter);
        }

        // Switch to the profile
        Intent switchProfileIntent = new Intent();
        switchProfileIntent.setAction(DW_ACTION);
        switchProfileIntent.setPackage(DW_PACKAGE);
        switchProfileIntent.putExtra(DW_SWITCH_PROFILE, PROFILE_NAME);
        sendBroadcast(switchProfileIntent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(scanReceiver);
        } catch (Exception ignored) {}
    }

    /**
     * Creates and configures the DataWedge profile using Zebra's official Workflow
     * architecture, adapted specifically for "scan_and_snap" on the AC670 imager.
     */
    void createProfile() {
        Bundle bMain = new Bundle();
        Bundle bConfigWorkflow = new Bundle();
        ArrayList<Bundle> bundlePluginConfig = new ArrayList<>();

        /*###### Configurations for Workflow Input [Start] ######*/
        bConfigWorkflow.putString("PLUGIN_NAME", "WORKFLOW");
        bConfigWorkflow.putString("RESET_CONFIG", "true");
        bConfigWorkflow.putString("workflow_input_enabled", "true");
        bConfigWorkflow.putString("selected_workflow_name", "scan_and_snap");
        bConfigWorkflow.putString("workflow_input_source", "1"); // 1 = Imager
        /*###### Configurations for Workflow Input [Finish] ######*/

        Bundle paramList = new Bundle();
        paramList.putString("workflow_name", "scan_and_snap");
        paramList.putString("workflow_input_source", "1");

        // Barcode Tracker Module
        Bundle paramSetContainerDecoderModule = new Bundle();
        paramSetContainerDecoderModule.putString("module", "BarcodeTrackerModule");
        Bundle moduleContainerDecoderModule = new Bundle();
        moduleContainerDecoderModule.putString("session_timeout", "16000");
        moduleContainerDecoderModule.putString("illumination", "torch");
        moduleContainerDecoderModule.putString("decode_and_highlight_barcodes", "3"); // 3 = Decode and Highlight
        paramSetContainerDecoderModule.putBundle("module_params", moduleContainerDecoderModule);

        // Feedback Module
        Bundle paramSetFeedbackModule = new Bundle();
        paramSetFeedbackModule.putString("module", "FeedbackModule");
        Bundle moduleParamsFeedback = new Bundle();
        moduleParamsFeedback.putString("decode_haptic_feedback", "false");
        moduleParamsFeedback.putString("decode_audio_feedback_uri", "None");
        moduleParamsFeedback.putString("volume_slider_type", "0"); // 0 = Ringer
        moduleParamsFeedback.putString("decoding_led_feedback", "true");
        paramSetFeedbackModule.putBundle("module_params", moduleParamsFeedback);

        ArrayList<Bundle> paramSetList = new ArrayList<>();
        paramSetList.add(paramSetContainerDecoderModule);
        paramSetList.add(paramSetFeedbackModule);

        paramList.putParcelableArrayList("workflow_params", paramSetList);

        ArrayList<Bundle> workFlowList = new ArrayList<>();
        workFlowList.add(paramList);
        bConfigWorkflow.putParcelableArrayList("PARAM_LIST", workFlowList);

        bundlePluginConfig.add(bConfigWorkflow);

        /*###### Configurations for Intent Output [Start] ######*/
        Bundle bConfigIntent = new Bundle();
        Bundle bParamsIntent = new Bundle();
        bConfigIntent.putString("PLUGIN_NAME", "INTENT");
        bConfigIntent.putString("RESET_CONFIG", "true");
        bParamsIntent.putString("intent_output_enabled", "true");
        bParamsIntent.putString("intent_action", INTENT_ACTION);
        bParamsIntent.putString("intent_category", "android.intent.category.DEFAULT");
        bParamsIntent.putInt("intent_delivery", 2); // 2 = Broadcast
        bParamsIntent.putString("intent_use_content_provider", "true");
        bConfigIntent.putBundle("PARAM_LIST", bParamsIntent);
        bundlePluginConfig.add(bConfigIntent);
        /*###### Configurations for Intent Output [Finish] ######*/

        bMain.putParcelableArrayList("PLUGIN_CONFIG", bundlePluginConfig);

        /*###### Associate this application to the profile [Start] ######*/
        Bundle configApplicationList = new Bundle();
        configApplicationList.putString("PACKAGE_NAME", getPackageName());
        configApplicationList.putStringArray("ACTIVITY_LIST", new String[]{"*"});
        bMain.putParcelableArray("APP_LIST", new Bundle[]{
                configApplicationList
        });
        /*###### Associate this application to the profile [Finish] ######*/

        bMain.putString("PROFILE_NAME", PROFILE_NAME);
        bMain.putString("PROFILE_ENABLED", "true");
        bMain.putString("CONFIG_MODE", "CREATE_IF_NOT_EXIST");
        bMain.putString("RESET_CONFIG", "true");

        Intent iSetConfig = new Intent();
        iSetConfig.setAction("com.symbol.datawedge.api.ACTION");
        iSetConfig.setPackage(DW_PACKAGE);
        iSetConfig.putExtra("com.symbol.datawedge.api.SET_CONFIG", bMain);
        iSetConfig.putExtra("SEND_RESULT", "COMPLETE_RESULT");
        iSetConfig.putExtra("COMMAND_IDENTIFIER", "CREATE_PROFILE");
        this.sendBroadcast(iSetConfig);
        Log.d(TAG, "createProfile() broadcast sent for Scan and Snap");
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
     * Handles Scan and Snap output from DataWedge.
     * Comprehensive extractor supporting Workflow Bundle lists, JSON strings,
     * ContentProvider URIs, and direct barcode extras.
     */
    private void handleDataWedgeIntent(Intent intent) {
        boolean dataProcessed = false;
        Bundle extras = intent.getExtras();

        if (extras == null) {
            Log.w(TAG, "Intent has no extras");
            return;
        }

        // Diagnostic log: Print all incoming extra keys
        Set<String> keys = extras.keySet();
        for (String key : keys) {
            Object val = extras.get(key);
            Log.d(TAG, "Extra [" + key + "] type=" + (val != null ? val.getClass().getSimpleName() : "null"));
        }

        // =========================================================================
        // Path 1: Workflow Data delivered as an ArrayList of Bundles
        // (Standard DataWedge Workflow output format for Scan and Snap)
        // =========================================================================
        ArrayList<Bundle> workflowBundles = null;
        if (extras.containsKey("com.symbol.datawedge.workflow_data")) {
            workflowBundles = extras.getParcelableArrayList("com.symbol.datawedge.workflow_data");
        } else if (extras.containsKey("com.symbol.datawedge.data") && extras.get("com.symbol.datawedge.data") instanceof ArrayList) {
            workflowBundles = extras.getParcelableArrayList("com.symbol.datawedge.data");
        }

        if (workflowBundles != null && !workflowBundles.isEmpty()) {
            Log.d(TAG, "Processing Workflow Bundle list (size=" + workflowBundles.size() + ")");
            StringBuilder barcodesBuilder = new StringBuilder();

            for (Bundle itemBundle : workflowBundles) {
                // Check for barcode string
                String barcode = null;
                if (itemBundle.containsKey("data")) {
                    barcode = itemBundle.getString("data");
                } else if (itemBundle.containsKey("string_data")) {
                    barcode = itemBundle.getString("string_data");
                }

                if (barcode != null && !barcode.isEmpty()) {
                    String symbology = itemBundle.getString("label_type", "");
                    lastDecodedBarcode = barcode;
                    barcodesBuilder.append(barcode);
                    if (!symbology.isEmpty()) {
                        barcodesBuilder.append(" (").append(symbology).append(")");
                    }
                    barcodesBuilder.append("\n");
                    dataProcessed = true;
                }

                // Check for image URI (ContentProvider delivery)
                if (itemBundle.containsKey("uri")) {
                    String uriString = itemBundle.getString("uri");
                    int orientation = itemBundle.getInt("orientation", 0);
                    Log.d(TAG, "Workflow image URI: " + uriString);
                    Bitmap bmp = fetchImageFromDataWedgeUri(uriString, orientation);
                    if (bmp != null) {
                        lastCapturedBitmap = bmp;
                        ivBagPhoto.setImageBitmap(bmp);
                        btnSaveImage.setEnabled(true);
                        dataProcessed = true;
                    }
                }
                // Check for direct image byte array
                else if (itemBundle.containsKey("raw_data")) {
                    byte[] rawBytes = itemBundle.getByteArray("raw_data");
                    if (rawBytes != null && rawBytes.length > 0) {
                        Bitmap bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length);
                        if (bmp != null) {
                            lastCapturedBitmap = bmp;
                            ivBagPhoto.setImageBitmap(bmp);
                            btnSaveImage.setEnabled(true);
                            dataProcessed = true;
                        }
                    }
                }
            }

            if (barcodesBuilder.length() > 0) {
                tvBarcodeData.setText("Bag Tag: " + barcodesBuilder.toString().trim());
            }
        }

        // =========================================================================
        // Path 2: Workflow Data delivered as a JSON String
        // =========================================================================
        if (!dataProcessed && extras.containsKey("com.symbol.datawedge.data") && extras.get("com.symbol.datawedge.data") instanceof String) {
            String jsonData = extras.getString("com.symbol.datawedge.data");
            Log.d(TAG, "Processing Workflow JSON String: " + jsonData);

            if (jsonData != null && !jsonData.trim().isEmpty()) {
                try {
                    JSONArray jsonArray = new JSONArray(jsonData);
                    StringBuilder barcodesBuilder = new StringBuilder();

                    for (int i = 0; i < jsonArray.length(); i++) {
                        JSONObject workflowObj = jsonArray.getJSONObject(i);

                        if (workflowObj.has("string_data") || workflowObj.has("data")) {
                            String barcode = workflowObj.optString("string_data", workflowObj.optString("data", ""));
                            String symbology = workflowObj.optString("barcodetype", workflowObj.optString("label_type", ""));
                            if (!barcode.isEmpty()) {
                                lastDecodedBarcode = barcode;
                                barcodesBuilder.append(barcode);
                                if (!symbology.isEmpty()) {
                                    barcodesBuilder.append(" (").append(symbology).append(")");
                                }
                                barcodesBuilder.append("\n");
                                dataProcessed = true;
                            }
                        }

                        if (workflowObj.has("uri")) {
                            String uriString = workflowObj.getString("uri");
                            int orientation = workflowObj.optInt("orientation", 0);
                            Bitmap bmp = fetchImageFromDataWedgeUri(uriString, orientation);
                            if (bmp != null) {
                                lastCapturedBitmap = bmp;
                                ivBagPhoto.setImageBitmap(bmp);
                                btnSaveImage.setEnabled(true);
                                dataProcessed = true;
                            }
                        } else if (workflowObj.has("byte_data")) {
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
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error parsing Workflow JSON string", e);
                }
            }
        }

        // =========================================================================
        // Path 3: Direct Barcode / ContentProvider fallbacks
        // =========================================================================
        if (extras.containsKey("com.symbol.datawedge.data_string")) {
            String barcode = extras.getString("com.symbol.datawedge.data_string");
            String symbology = extras.getString("com.symbol.datawedge.label_type");
            Log.d(TAG, "Direct Barcode extra: " + barcode + " (" + symbology + ")");
            if (barcode != null && !barcode.isEmpty()) {
                lastDecodedBarcode = barcode;
                tvBarcodeData.setText("Bag Tag: " + barcode + (symbology != null ? " (" + symbology + ")" : ""));
                dataProcessed = true;
            }
        }

        if (extras.containsKey("com.symbol.datawedge.image_data")) {
            byte[] imageBytes = extras.getByteArray("com.symbol.datawedge.image_data");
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

        if (dataProcessed) {
            Toast.makeText(this, "Scan & Snap received!", Toast.LENGTH_SHORT).show();
        } else {
            Log.w(TAG, "Broadcast received but no recognized barcode or image payload found.");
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
                    if (dataIdx != -1) {
                        baos.write(cursor.getBlob(dataIdx));
                    }
                    String nextUri = (nextUriIdx != -1) ? cursor.getString(nextUriIdx) : null;
                    cursor.close();

                    if (nextUri == null || nextUri.isEmpty()) {
                        break;
                    }
                    cursor = getContentResolver().query(Uri.parse(nextUri), null, null, null, null);
                } while (cursor != null && cursor.moveToFirst());
            }

            byte[] imageBytes = baos.toByteArray();
            if (imageBytes.length == 0) {
                Log.w(TAG, "ContentProvider returned 0 bytes for URI: " + uriString);
                return null;
            }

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
}



