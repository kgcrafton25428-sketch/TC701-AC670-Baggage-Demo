package com.zebra.baggagedemo;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.YuvImage;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.content.res.AppCompatResources;

import com.google.android.material.button.MaterialButton;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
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
    private static final String DW_RESULT_ACTION = "com.symbol.datawedge.api.RESULT_ACTION";
    private static final String DW_SWITCH_PROFILE = "com.symbol.datawedge.api.SWITCH_TO_PROFILE";
    private static final String INTENT_ACTION = "com.zebra.baggagedemo.ACTION";

    // Zebra OEMinfo System Properties URI
    private static final String OEM_INFO_URI = "content://oem_info/oeminfo";

    // UI Widgets
    private TextView tvHardwareWarningBanner;
    private TextView tvInstructions;
    private TextView tvBarcodeData;
    private TextView tvBarcodeSymbology;
    private TextView tvBarcodeLength;
    private ImageView ivBagPhoto;
    private MaterialButton btnSaveImage;
    private MaterialButton btnSoftScan;

    // Captured Data State
    private Bitmap lastCapturedBitmap = null;
    private String lastDecodedBarcode = "UNKNOWN_TAG";

    // Hardware & Verification State
    private boolean isAC670Present = false;
    private String detectedScannerModel = "Unknown";
    private boolean isReceiverRegistered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Enable vector drawable support across all API levels
        AppCompatDelegate.setCompatVectorFromResourcesEnabled(true);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Setup custom interactive Action Bar with directly clickable Zebra logo and title
        setupInteractiveActionBar();

        tvHardwareWarningBanner = findViewById(R.id.tvHardwareWarningBanner);
        tvInstructions = findViewById(R.id.tvInstructions);
        tvBarcodeData = findViewById(R.id.tvBarcodeData);
        tvBarcodeSymbology = findViewById(R.id.tvBarcodeSymbology);
        tvBarcodeLength = findViewById(R.id.tvBarcodeLength);
        ivBagPhoto = findViewById(R.id.ivBagPhoto);
        btnSaveImage = findViewById(R.id.btnSaveImage);
        btnSoftScan = findViewById(R.id.btnSoftScan);

        // Allow tapping instructions banner to trigger an immediate GET_CONFIG dump to Logcat
        tvInstructions.setOnClickListener(v -> {
            Toast.makeText(MainActivity.this, "Requesting DataWedge Profile Dump...", Toast.LENGTH_SHORT).show();
            retrieveProfileConfig();
        });

        // Register scan and result receiver early in onCreate so responses are never missed
        registerScanReceiverSafely();

        // Step 1: Strictly verify physical presence of AC670 scan engine via Zebra OEMinfo ContentProvider
        verifyHardwareAndScanEngine();

        // Step 2: Create or update DataWedge profile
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

    /**
     * Replaces standard Action Bar decor with a custom layout containing
     * a clickable Zebra head logo and title that launches the Acknowledgements dialog.
     * This guarantees 100% click reliability across all Android versions.
     */
    private void setupInteractiveActionBar() {
        if (getSupportActionBar() == null) return;

        getSupportActionBar().setDisplayShowCustomEnabled(true);
        getSupportActionBar().setDisplayShowTitleEnabled(false);
        getSupportActionBar().setDisplayShowHomeEnabled(false);

        LinearLayout customBar = new LinearLayout(this);
        customBar.setOrientation(LinearLayout.HORIZONTAL);
        customBar.setGravity(Gravity.CENTER_VERTICAL);
        customBar.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        // Clickable Zebra Head Logo
        ImageView ivLogo = new ImageView(this);
        Drawable logoDrawable = AppCompatResources.getDrawable(this, R.drawable.ic_zebra_logo);
        if (logoDrawable != null) {
            ivLogo.setImageDrawable(logoDrawable);
        }
        int paddingRight = (int) (12 * getResources().getDisplayMetrics().density);
        ivLogo.setPadding(0, 0, paddingRight, 0);
        ivLogo.setClickable(true);
        ivLogo.setFocusable(true);
        ivLogo.setContentDescription("Zebra Logo - About & Acknowledgements");
        ivLogo.setOnClickListener(v -> showAboutDialog());

        // Clickable Title Text
        TextView tvTitle = new TextView(this);
        tvTitle.setText(R.string.app_name);
        tvTitle.setTextSize(18);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setClickable(true);
        tvTitle.setFocusable(true);
        tvTitle.setOnClickListener(v -> showAboutDialog());

        customBar.addView(ivLogo);
        customBar.addView(tvTitle);

        getSupportActionBar().setCustomView(customBar);
    }

    /**
     * Displays an Acknowledgement & About dialog containing creator information,
     * versioning, build date, and technical specifications.
     */
    public void showAboutDialog() {
        Log.d(TAG, "Opening About & Acknowledgements dialog");
        String versionName = "1.0";
        try {
            versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {}

        String message = "Zebra Baggage Scan & Snap Demo\n\n"
                + "• Created by: Ken Crafton (pgw786@zebra.com)\n"
                + "• Version: " + versionName + "\n"
                + "• Release Date: 4 December 2026\n"
                + "• Target Platform: Zebra 6690 / Android 15\n"
                + "• Scan Engine: Zebra AC670 Color Imager\n"
                + "• Scanning Architecture: DataWedge 15.0+ Scan and Snap Workflow\n\n"
                + "Demonstration application showcasing simultaneous Interleaved 2 of 5 "
                + "airline baggage tag decoding and high-resolution color photo capture in a single trigger pull.";

        // Tint dialog icon so it is crisp and visible against both light and dark alert dialogs
        Drawable dialogIcon = AppCompatResources.getDrawable(this, R.drawable.ic_zebra_logo);
        if (dialogIcon != null) {
            dialogIcon = dialogIcon.mutate();
            dialogIcon.setTint(getResources().getColor(R.color.black, getTheme()));
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.about_dialog_title)
                .setIcon(dialogIcon != null ? dialogIcon : AppCompatResources.getDrawable(this, R.drawable.ic_luggage))
                .setMessage(message)
                .setPositiveButton(R.string.btn_ok, (dialog, which) -> dialog.dismiss())
                .show();
    }

    /**
     * Strictly verifies if the host device contains the physical Zebra AC670 color scan engine.
     * Queries Zebra's official OEMinfo Content Provider (content://oem_info/oeminfo) for
     * ro.vendor.zebra.scanner.model, followed by direct build.prop file parsing and property fallbacks.
     */
    private void verifyHardwareAndScanEngine() {
        Log.d(TAG, "Checking hardware scan engine...");

        // 1. Primary Strategy: Zebra's official OEMinfo ContentProvider system properties table
        String oemModel = getZebraOemInfoProperty("ro.vendor.zebra.scanner.model");
        if (!oemModel.isEmpty()) {
            detectedScannerModel = oemModel;
            Log.d(TAG, "Zebra OEMinfo retrieved ro.vendor.zebra.scanner.model: " + detectedScannerModel);
        }

        // 2. Secondary Strategy: Direct /vendor/build.prop parsing
        if ("Unknown".equals(detectedScannerModel) || detectedScannerModel.isEmpty()) {
            String fileScanner = getPropFromBuildPropFiles("ro.vendor.zebra.scanner.model");
            if (fileScanner != null && !fileScanner.trim().isEmpty()) {
                detectedScannerModel = fileScanner.trim();
                Log.d(TAG, "Extracted scanner model from build.prop = " + detectedScannerModel);
            }
        }

        // 3. Tertiary Strategy: Property service fallback
        if ("Unknown".equals(detectedScannerModel) || detectedScannerModel.isEmpty()) {
            String scannerModelProp = getSystemProperty("ro.vendor.zebra.scanner.model");
            Log.d(TAG, "Hardware property [ro.vendor.zebra.scanner.model] = " + scannerModelProp);
            if (scannerModelProp != null && !scannerModelProp.trim().isEmpty()) {
                detectedScannerModel = scannerModelProp.trim();
            }
        }

        // 4. Quaternary Strategy: Alternate candidate properties
        if ("Unknown".equals(detectedScannerModel) || detectedScannerModel.isEmpty()) {
            String[] fallbackProps = new String[]{
                    "ro.vendor.symbol.scanner",
                    "ro.symbol.scanner",
                    "ro.device.scanner"
            };
            for (String prop : fallbackProps) {
                String val = getZebraOemInfoProperty(prop);
                if (val.isEmpty()) val = getPropFromBuildPropFiles(prop);
                if (val.isEmpty()) val = getSystemProperty(prop);
                if (!val.isEmpty()) {
                    Log.d(TAG, "Fallback property [" + prop + "] = " + val);
                    detectedScannerModel = val;
                    break;
                }
            }
        }

        // Evaluate whether the AC670 color scan engine is confirmed
        if (detectedScannerModel.toUpperCase(Locale.US).contains("AC670")) {
            isAC670Present = true;
            Log.d(TAG, "Verified AC670 scan engine present (" + detectedScannerModel + "). Proceeding.");
            tvHardwareWarningBanner.setVisibility(View.GONE);
        } else {
            Log.e(TAG, "Non-AC670 scan engine detected! Found: " + detectedScannerModel + " (Model: " + Build.MODEL + ")");
            isAC670Present = false;
            showHardwareIncompatibleDialog();
        }
    }

    /**
     * Queries Zebra's official OEMinfo Content Provider (content://oem_info/oeminfo)
     * using the property key as the query selection.
     */
    private String getZebraOemInfoProperty(String propertyKey) {
        Log.d(TAG, "Querying Zebra OEMinfo for: " + propertyKey);
        Cursor cursor = null;
        try {
            Uri uri = Uri.parse(OEM_INFO_URI);
            cursor = getContentResolver().query(uri, null, propertyKey, null, null);

            if (cursor != null && cursor.moveToFirst()) {
                int colIdx = cursor.getColumnIndex("value");
                if (colIdx != -1) {
                    String val = cursor.getString(colIdx);
                    if (val != null && !val.trim().isEmpty()) {
                        Log.d(TAG, "OEMinfo [" + propertyKey + "] -> value = " + val.trim());
                        return val.trim();
                    }
                } else {
                    // Fallback: check all columns if column name varies
                    for (int i = 0; i < cursor.getColumnCount(); i++) {
                        String col = cursor.getColumnName(i);
                        String val = cursor.getString(i);
                        Log.d(TAG, "OEMinfo col [" + col + "] = " + val);
                        if (val != null && !val.trim().isEmpty()) {
                            return val.trim();
                        }
                    }
                }
            } else {
                Log.d(TAG, "OEMinfo cursor null or empty for: " + propertyKey);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying OEMinfo for: " + propertyKey, e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return "";
    }

    /**
     * Reads a property directly from Android build.prop files on disk.
     */
    private String getPropFromBuildPropFiles(String key) {
        String[] propPaths = new String[]{
                "/vendor/build.prop",
                "/system/build.prop",
                "/odm/etc/build.prop",
                "/product/build.prop",
                "/vendor/default.prop"
        };

        for (String path : propPaths) {
            File file = new File(path);
            if (file.exists() && file.canRead()) {
                try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (line.startsWith("#") || line.isEmpty()) continue;
                        if (line.startsWith(key + "=")) {
                            String value = line.substring(key.length() + 1).trim();
                            Log.d(TAG, "Found property [" + key + "] in " + path + " = " + value);
                            return value;
                        }
                    }
                } catch (Exception e) {
                    Log.d(TAG, "Error reading " + path + ": " + e.getMessage());
                }
            }
        }
        return "";
    }

    /**
     * Reads Android system property via /system/bin/getprop and reflection.
     */
    private String getSystemProperty(String key) {
        // Exec attempt via /system/bin/getprop
        try {
            Process process = Runtime.getRuntime().exec(new String[]{"/system/bin/getprop", key});
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            String line = reader.readLine();
            reader.close();
            process.destroy();
            if (line != null && !line.trim().isEmpty()) {
                return line.trim();
            }
        } catch (Exception ex) {
            Log.d(TAG, "getprop exec failed for " + key + ": " + ex.getMessage());
        }

        // Fallback: Reflection on android.os.SystemProperties
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method get = c.getMethod("get", String.class, String.class);
            String val = (String) get.invoke(c, key, "");
            if (val != null && !val.trim().isEmpty()) {
                return val.trim();
            }
        } catch (Exception ex) {
            Log.d(TAG, "SystemProperties reflection exception for " + key + ": " + ex.getMessage());
        }

        return "";
    }

    /**
     * Displays a blocking error dialog when the device lacks the AC670 scan engine.
     * The app cannot function without the color scan engine, so only the Exit Application option is provided.
     */
    private void showHardwareIncompatibleDialog() {
        tvHardwareWarningBanner.setVisibility(View.VISIBLE);
        tvHardwareWarningBanner.setText(getString(R.string.hw_warning_banner) + " (" + detectedScannerModel + ")");

        String message = String.format(Locale.US, getString(R.string.hw_warning_message),
                Build.MANUFACTURER + " " + Build.MODEL, detectedScannerModel);

        new AlertDialog.Builder(this)
                .setTitle(R.string.hw_warning_title)
                .setMessage(message)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setCancelable(false)
                .setPositiveButton(R.string.btn_exit, (dialog, which) -> finish())
                .show();
    }

    private synchronized void registerScanReceiverSafely() {
        if (!isReceiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(INTENT_ACTION);
            filter.addAction(DW_RESULT_ACTION);
            filter.addCategory(Intent.CATEGORY_DEFAULT);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(scanReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(scanReceiver, filter);
            }
            isReceiverRegistered = true;
            Log.d(TAG, "scanReceiver registered for DATA and RESULT_ACTION");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerScanReceiverSafely();

        // Switch to the profile
        Intent switchProfileIntent = new Intent();
        switchProfileIntent.setAction(DW_ACTION);
        switchProfileIntent.setPackage(DW_PACKAGE);
        switchProfileIntent.putExtra(DW_SWITCH_PROFILE, PROFILE_NAME);
        sendBroadcast(switchProfileIntent);

        // Query and dump GET_CONFIG 400ms after resuming so active settings and workflow status are verified
        new Handler(Looper.getMainLooper()).postDelayed(this::retrieveProfileConfig, 400);
    }

    @Override
    protected void onPause() {
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isReceiverRegistered) {
            try {
                unregisterReceiver(scanReceiver);
                isReceiverRegistered = false;
            } catch (Exception ignored) {}
        }
    }

    /**
     * Creates and configures the DataWedge profile.
     * 
     * Uses Zebra's native Scan and Snap workflow schema confirmed via GET_CONFIG:
     * - Item #0: BarcodeTrackerModule (session timeout, illumination, decode & highlight)
     * - Item #1: DataProcessorModule (barcode_decode_options = "2" mandatory decode for photo)
     * - Item #2: BarcodeDecoderModule (configures decoders like decoder_i2of5 with length 10)
     * - Item #3: FeedbackModule (haptics, LED)
     */
    void createProfile() {
        Bundle bMain = new Bundle();
        ArrayList<Bundle> bundlePluginConfig = new ArrayList<>();

        /*###### 1. Configurations for WORKFLOW Input [Start] ######*/
        Bundle bConfigWorkflow = new Bundle();
        bConfigWorkflow.putString("PLUGIN_NAME", "WORKFLOW");
        bConfigWorkflow.putString("RESET_CONFIG", "true");
        bConfigWorkflow.putString("workflow_input_enabled", "true");
        bConfigWorkflow.putString("selected_workflow_name", "scan_and_snap");
        bConfigWorkflow.putString("workflow_input_source", "1"); // 1 = Imager (AC670)

        Bundle paramList = new Bundle();
        paramList.putString("workflow_name", "scan_and_snap");
        paramList.putString("workflow_input_source", "1");

        // Module #0: Barcode Tracker Module
        Bundle paramSetContainerDecoderModule = new Bundle();
        paramSetContainerDecoderModule.putString("module", "BarcodeTrackerModule");
        Bundle moduleContainerDecoderModule = new Bundle();
        moduleContainerDecoderModule.putString("session_timeout", "16000");
        moduleContainerDecoderModule.putString("illumination", "torch");
        moduleContainerDecoderModule.putString("decode_and_highlight", "3");
        moduleContainerDecoderModule.putString("decode_and_highlight_barcodes", "3"); // 3 = Decode and Highlight
        paramSetContainerDecoderModule.putBundle("module_params", moduleContainerDecoderModule);

        // Module #1: Data Processor Module (Mandatory decode required for image capture)
        Bundle paramSetDataProcessorModule = new Bundle();
        paramSetDataProcessorModule.putString("module", "DataProcessorModule");
        Bundle moduleParamsDataProcessor = new Bundle();
        moduleParamsDataProcessor.putString("barcode_decode_options", "2"); // 2 = Mandatory decode required
        paramSetDataProcessorModule.putBundle("module_params", moduleParamsDataProcessor);

        // Module #2: Barcode Decoder Module (Controls Decoders in Workflow / Scan and Snap)
        // Confirmed via DataWedge GET_CONFIG dump: this is where Scan and Snap reads its decoders
        Bundle paramSetBarcodeDecoderModule = new Bundle();
        paramSetBarcodeDecoderModule.putString("module", "BarcodeDecoderModule");
        Bundle moduleParamsBarcodeDecoder = new Bundle();
        moduleParamsBarcodeDecoder.putString("decoder_i2of5", "true");
        moduleParamsBarcodeDecoder.putString("decoder_i2of5_length1", "10");
        moduleParamsBarcodeDecoder.putString("decoder_i2of5_length2", "10");
        moduleParamsBarcodeDecoder.putString("decoder_i2of5_check_digit", "0");
        // Keep standard retail symbologies enabled for testing
        moduleParamsBarcodeDecoder.putString("decoder_upca", "true");
        moduleParamsBarcodeDecoder.putString("decoder_code128", "true");
        moduleParamsBarcodeDecoder.putString("decoder_code39", "true");
        moduleParamsBarcodeDecoder.putString("decoder_ean13", "true");
        paramSetBarcodeDecoderModule.putBundle("module_params", moduleParamsBarcodeDecoder);

        // Module #3: Feedback Module
        Bundle paramSetFeedbackModule = new Bundle();
        paramSetFeedbackModule.putString("module", "FeedbackModule");
        Bundle moduleParamsFeedback = new Bundle();
        moduleParamsFeedback.putString("decode_haptic_feedback", "true");
        moduleParamsFeedback.putString("decode_audio_feedback_uri", "None");
        moduleParamsFeedback.putString("volume_slider_type", "0");
        moduleParamsFeedback.putString("decoding_led_feedback", "true");
        paramSetFeedbackModule.putBundle("module_params", moduleParamsFeedback);

        ArrayList<Bundle> paramSetList = new ArrayList<>();
        paramSetList.add(paramSetContainerDecoderModule);
        paramSetList.add(paramSetDataProcessorModule);
        paramSetList.add(paramSetBarcodeDecoderModule);
        paramSetList.add(paramSetFeedbackModule);

        paramList.putParcelableArrayList("workflow_params", paramSetList);

        ArrayList<Bundle> workFlowList = new ArrayList<>();
        workFlowList.add(paramList);
        bConfigWorkflow.putParcelableArrayList("PARAM_LIST", workFlowList);

        bundlePluginConfig.add(bConfigWorkflow);
        /*###### 1. Configurations for WORKFLOW Input [Finish] ######*/

        /*###### 2. Configurations for INTENT Output [Start] ######*/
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
        /*###### 2. Configurations for INTENT Output [Finish] ######*/

        bMain.putParcelableArrayList("PLUGIN_CONFIG", bundlePluginConfig);

        /*###### Associate application to profile [Start] ######*/
        Bundle configApplicationList = new Bundle();
        configApplicationList.putString("PACKAGE_NAME", getPackageName());
        configApplicationList.putStringArray("ACTIVITY_LIST", new String[]{"*"});
        bMain.putParcelableArray("APP_LIST", new Bundle[]{configApplicationList});
        /*###### Associate application to profile [Finish] ######*/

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
        Log.d(TAG, "createProfile() broadcast sent with WORKFLOW (including BarcodeDecoderModule) + INTENT");
    }

    /**
     * Issues DataWedge's GET_CONFIG API to retrieve all settings for Baggage_AC670_Demo.
     */
    public void retrieveProfileConfig() {
        Log.d(TAG, "Querying DataWedge GET_CONFIG for profile: " + PROFILE_NAME);
        Bundle bMain = new Bundle();
        bMain.putString("PROFILE_NAME", PROFILE_NAME);

        Bundle bConfig = new Bundle();
        ArrayList<String> pluginList = new ArrayList<>();
        pluginList.add("WORKFLOW");
        pluginList.add("BARCODE");
        pluginList.add("INTENT");
        bConfig.putStringArrayList("PLUGIN_NAME", pluginList);
        bMain.putBundle("PLUGIN_CONFIG", bConfig);

        Intent getCfgIntent = new Intent();
        getCfgIntent.setAction(DW_ACTION);
        getCfgIntent.setPackage(DW_PACKAGE);
        getCfgIntent.putExtra("com.symbol.datawedge.api.GET_CONFIG", bMain);
        getCfgIntent.putExtra("SEND_RESULT", "COMPLETE_RESULT");
        getCfgIntent.putExtra("COMMAND_IDENTIFIER", "GET_CONFIG_DUMP");
        sendBroadcast(getCfgIntent);
    }

    /**
     * Recursively traverses a Bundle structure and logs all keys and values to Logcat.
     */
    private void dumpBundleToLogcat(String prefix, Bundle bundle) {
        if (bundle == null) return;
        Set<String> keys = bundle.keySet();
        for (String key : keys) {
            Object val = bundle.get(key);
            if (val instanceof Bundle) {
                Log.d(TAG, prefix + "[" + key + "] -> Bundle:");
                dumpBundleToLogcat(prefix + "  ", (Bundle) val);
            } else if (val instanceof ArrayList) {
                ArrayList<?> list = (ArrayList<?>) val;
                Log.d(TAG, prefix + "[" + key + "] -> ArrayList (size=" + list.size() + "):");
                for (int i = 0; i < list.size(); i++) {
                    Object item = list.get(i);
                    if (item instanceof Bundle) {
                        Log.d(TAG, prefix + "  Item #" + i + " -> Bundle:");
                        dumpBundleToLogcat(prefix + "    ", (Bundle) item);
                    } else {
                        Log.d(TAG, prefix + "  Item #" + i + " = " + item);
                    }
                }
            } else if (val instanceof Object[]) {
                Object[] arr = (Object[]) val;
                Log.d(TAG, prefix + "[" + key + "] -> Array (len=" + arr.length + "):");
                for (int i = 0; i < arr.length; i++) {
                    Object item = arr[i];
                    if (item instanceof Bundle) {
                        Log.d(TAG, prefix + "  Item #" + i + " -> Bundle:");
                        dumpBundleToLogcat(prefix + "    ", (Bundle) item);
                    } else {
                        Log.d(TAG, prefix + "  Item #" + i + " = " + item);
                    }
                }
            } else {
                Log.d(TAG, prefix + "[" + key + "] = " + val);
            }
        }
    }

    /**
     * Translates DataWedge's numeric barcodetype, label_type, or string codes into human-readable symbology names.
     */
    private String getSymbologyName(String barcodeType, String barcodeData) {
        if (barcodeType == null || barcodeType.trim().isEmpty()) {
            if (barcodeData != null && barcodeData.matches("^\\d{12}$")) {
                return "UPC-A";
            } else if (barcodeData != null && barcodeData.matches("^\\d{10}$")) {
                return "Interleaved 2 of 5 (Baggage Tag)";
            } else if (barcodeData != null && barcodeData.matches("^\\d{13}$")) {
                return "EAN-13";
            }
            return "Unknown";
        }

        String typeClean = barcodeType.trim().toUpperCase(Locale.US)
                .replace("LABEL-TYPE-", "")
                .replace("LABEL_TYPE_", "");

        switch (typeClean) {
            case "1":
            case "CODE39":
                return "Code 39";
            case "2":
            case "CODABAR":
                return "Codabar";
            case "3":
            case "CODE128":
                return "Code 128";
            case "4":
            case "D2OF5":
                return "Discrete 2 of 5";
            case "5":
            case "6":
            case "10":
            case "I2OF5":
            case "INTERLEAVED2OF5":
                return "Interleaved 2 of 5";
            case "7":
            case "EAN8":
                return "EAN-8";
            case "8":
            case "UPCA":
                return "UPC-A";
            case "9":
            case "UPCE":
            case "UPCE0":
                return "UPC-E";
            case "11":
            case "EAN13":
                return "EAN-13";
            case "12":
            case "CODE11":
                return "Code 11";
            case "14":
            case "MSI":
                return "MSI";
            case "19":
            case "M2OF5":
                return "Matrix 2 of 5";
            case "17":
            case "21":
            case "PDF417":
                return "PDF417";
            case "27":
            case "DATAMATRIX":
                return "Data Matrix";
            case "28":
            case "QRCODE":
                return "QR Code";
            case "36":
            case "DATABAR":
            case "GS1_DATABAR":
                return "GS1 DataBar";
            case "72":
            case "AZTEC":
                return "Aztec";
            default:
                if (typeClean.matches("^\\d+$")) {
                    return "Type " + typeClean;
                }
                return typeClean;
        }
    }

    /**
     * BroadcastReceiver listening for DataWedge intent delivery and API results
     */
    private final BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            Log.d(TAG, "Broadcast received: action=" + action);

            if (DW_RESULT_ACTION.equals(action)) {
                handleDataWedgeResult(intent);
            } else if (INTENT_ACTION.equals(action)) {
                handleDataWedgeIntent(intent);
            }
        }
    };

    /**
     * Handles DataWedge API responses such as GET_CONFIG results.
     */
    private void handleDataWedgeResult(Intent intent) {
        Bundle extras = intent.getExtras();
        if (extras == null) return;

        // Diagnostic log: Print all incoming result keys and their runtime types
        Set<String> keys = extras.keySet();
        for (String k : keys) {
            Object v = extras.get(k);
            Log.d(TAG, "Result Extra [" + k + "] type=" + (v != null ? v.getClass().getSimpleName() : "null") + " val=" + v);
        }

        String command = extras.getString("com.symbol.datawedge.api.COMMAND", extras.getString("COMMAND", ""));
        String commandId = extras.getString("com.symbol.datawedge.api.COMMAND_IDENTIFIER", extras.getString("COMMAND_IDENTIFIER", ""));
        String result = extras.getString("com.symbol.datawedge.api.RESULT", extras.getString("RESULT", ""));
        Log.d(TAG, "DataWedge API Result: command=" + command + ", id=" + commandId + ", result=" + result);

        // Check for GET_CONFIG result
        Bundle configBundle = null;
        if (extras.containsKey("com.symbol.datawedge.api.RESULT_GET_CONFIG")) {
            configBundle = extras.getBundle("com.symbol.datawedge.api.RESULT_GET_CONFIG");
        } else if (extras.containsKey("com.symbol.datawedge.api.GET_CONFIG_RESULT")) {
            configBundle = extras.getBundle("com.symbol.datawedge.api.GET_CONFIG_RESULT");
        }

        if (configBundle != null) {
            Log.d(TAG, "========== DATAWEDGE GET_CONFIG DUMP START ==========");
            dumpBundleToLogcat("", configBundle);
            Log.d(TAG, "========== DATAWEDGE GET_CONFIG DUMP END ==========");
        }
    }

    /**
     * Handles Scan and Snap output from DataWedge.
     * Parses the workflow JSON payload and processes both the barcode metadata and the color image.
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
        // Primary Path: Workflow Data delivered as a JSON String in extra "com.symbol.datawedge.data"
        // =========================================================================
        if (extras.containsKey("com.symbol.datawedge.data") && extras.get("com.symbol.datawedge.data") instanceof String) {
            String jsonData = extras.getString("com.symbol.datawedge.data");
            Log.d(TAG, "Processing Workflow JSON String: " + jsonData);

            if (jsonData != null && !jsonData.trim().isEmpty()) {
                try {
                    JSONArray jsonArray = new JSONArray(jsonData);

                    for (int i = 0; i < jsonArray.length(); i++) {
                        JSONObject workflowObj = jsonArray.getJSONObject(i);

                        // --- 1. Barcode Decoding Item ---
                        if (workflowObj.has("string_data") || workflowObj.has("data")) {
                            String barcode = workflowObj.optString("string_data", workflowObj.optString("data", ""));
                            String rawType = workflowObj.optString("barcodetype", workflowObj.optString("label_type", ""));
                            String lengthStr = workflowObj.optString("length", String.valueOf(barcode.length()));

                            if (!barcode.isEmpty()) {
                                lastDecodedBarcode = barcode;
                                String friendlySymbology = getSymbologyName(rawType, barcode);

                                tvBarcodeData.setText(barcode);
                                tvBarcodeSymbology.setText(friendlySymbology);
                                tvBarcodeLength.setText(lengthStr + " chars");

                                Log.d(TAG, "Barcode decoded: " + barcode + " | Symbology: " + friendlySymbology + " (raw: " + rawType + ") | Length: " + lengthStr);
                                dataProcessed = true;
                            }
                        }

                        // --- 2. Color Image Item (distinguished by imageformat, width, height) ---
                        if (workflowObj.has("imageformat") || workflowObj.has("width") || workflowObj.has("height")) {
                            String format = workflowObj.optString("imageformat", "YUV");
                            int width = Integer.parseInt(workflowObj.optString("width", "2048"));
                            int height = Integer.parseInt(workflowObj.optString("height", "1280"));
                            int orientation = Integer.parseInt(workflowObj.optString("orientation", "0"));
                            int stride = Integer.parseInt(workflowObj.optString("stride", String.valueOf(width)));
                            String uriString = workflowObj.optString("uri", "");

                            Log.d(TAG, "Found Image item: format=" + format + ", " + width + "x" + height + ", uri=" + uriString);

                            Bitmap bmp = null;
                            if (!uriString.isEmpty()) {
                                bmp = fetchImageFromDataWedgeUri(uriString, format, width, height, stride, orientation);
                            } else if (workflowObj.has("byte_data")) {
                                byte[] rawBytes = Base64.decode(workflowObj.getString("byte_data"), Base64.DEFAULT);
                                bmp = decodeRawBytesToBitmap(rawBytes, format, width, height, stride, orientation);
                            }

                            if (bmp != null) {
                                lastCapturedBitmap = bmp;
                                ivBagPhoto.setImageBitmap(bmp);
                                btnSaveImage.setEnabled(true);
                                dataProcessed = true;
                                Log.d(TAG, "Image successfully loaded and displayed in ImageView");
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error parsing Workflow JSON string", e);
                }
            }
        }

        // =========================================================================
        // Secondary Path: Workflow Data delivered as an ArrayList of Bundles
        // =========================================================================
        if (!dataProcessed) {
            ArrayList<Bundle> workflowBundles = null;
            if (extras.containsKey("com.symbol.datawedge.workflow_data")) {
                workflowBundles = extras.getParcelableArrayList("com.symbol.datawedge.workflow_data");
            } else if (extras.containsKey("com.symbol.datawedge.data") && extras.get("com.symbol.datawedge.data") instanceof ArrayList) {
                workflowBundles = extras.getParcelableArrayList("com.symbol.datawedge.data");
            }

            if (workflowBundles != null && !workflowBundles.isEmpty()) {
                Log.d(TAG, "Processing Workflow Bundle list (size=" + workflowBundles.size() + ")");
                for (Bundle itemBundle : workflowBundles) {
                    if (itemBundle.containsKey("string_data") || itemBundle.containsKey("data")) {
                        String barcode = itemBundle.getString("string_data", itemBundle.getString("data", ""));
                        String rawType = itemBundle.getString("barcodetype", itemBundle.getString("label_type", ""));
                        String lengthStr = itemBundle.getString("length", String.valueOf(barcode.length()));

                        if (!barcode.isEmpty()) {
                            lastDecodedBarcode = barcode;
                            String friendlySymbology = getSymbologyName(rawType, barcode);

                            tvBarcodeData.setText(barcode);
                            tvBarcodeSymbology.setText(friendlySymbology);
                            tvBarcodeLength.setText(lengthStr + " chars");
                            dataProcessed = true;
                        }
                    }

                    if (itemBundle.containsKey("imageformat") || itemBundle.containsKey("width")) {
                        String format = itemBundle.getString("imageformat", "YUV");
                        int width = itemBundle.getInt("width", 2048);
                        int height = itemBundle.getInt("height", 1280);
                        int orientation = itemBundle.getInt("orientation", 0);
                        int stride = itemBundle.getInt("stride", width);
                        String uriString = itemBundle.getString("uri", "");

                        Bitmap bmp = null;
                        if (!uriString.isEmpty()) {
                            bmp = fetchImageFromDataWedgeUri(uriString, format, width, height, stride, orientation);
                        } else if (itemBundle.containsKey("raw_data")) {
                            bmp = decodeRawBytesToBitmap(itemBundle.getByteArray("raw_data"), format, width, height, stride, orientation);
                        }

                        if (bmp != null) {
                            lastCapturedBitmap = bmp;
                            ivBagPhoto.setImageBitmap(bmp);
                            btnSaveImage.setEnabled(true);
                            dataProcessed = true;
                        }
                    }
                }
            }
        }

        // =========================================================================
        // Fallback: Direct Barcode extras (Only executed if Workflow didn't process)
        // =========================================================================
        if (!dataProcessed && extras.containsKey("com.symbol.datawedge.data_string")) {
            String barcode = extras.getString("com.symbol.datawedge.data_string");
            String rawType = extras.getString("com.symbol.datawedge.label_type", "");
            Log.d(TAG, "Direct Barcode extra fallback: " + barcode + " (" + rawType + ")");
            if (barcode != null && !barcode.isEmpty()) {
                lastDecodedBarcode = barcode;
                String friendlySymbology = getSymbologyName(rawType, barcode);

                tvBarcodeData.setText(barcode);
                tvBarcodeSymbology.setText(friendlySymbology);
                tvBarcodeLength.setText(barcode.length() + " chars");
                dataProcessed = true;
            }
        }

        if (dataProcessed) {
            Toast.makeText(this, "Scan & Snap received!", Toast.LENGTH_SHORT).show();
        } else {
            Log.w(TAG, "Broadcast received but no recognized barcode or image payload found.");
        }
    }

    /**
     * Reads raw image bytes from DataWedge's ContentProvider URI and converts them into a Bitmap.
     */
    private Bitmap fetchImageFromDataWedgeUri(String uriString, String format, int width, int height, int stride, int orientation) {
        try {
            Uri contentUri = Uri.parse(uriString);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();

            // Try standard InputStream first
            try (InputStream in = getContentResolver().openInputStream(contentUri)) {
                if (in != null) {
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        baos.write(buffer, 0, len);
                    }
                }
            } catch (Exception streamEx) {
                Log.d(TAG, "openInputStream not supported for this URI; falling back to Cursor query: " + streamEx.getMessage());
            }

            // Fallback to Cursor query if stream was empty
            if (baos.size() == 0) {
                Cursor cursor = getContentResolver().query(contentUri, null, null, null, null);
                if (cursor != null && cursor.moveToFirst()) {
                    int dataIdx = cursor.getColumnIndex("raw_data");
                    if (dataIdx == -1) dataIdx = cursor.getColumnIndex("data");

                    int nextUriIdx = cursor.getColumnIndex("next_data_uri");

                    do {
                        if (dataIdx != -1) {
                            byte[] chunk = cursor.getBlob(dataIdx);
                            if (chunk != null) baos.write(chunk);
                        }
                        String nextUri = (nextUriIdx != -1) ? cursor.getString(nextUriIdx) : null;
                        cursor.close();

                        if (nextUri == null || nextUri.isEmpty()) {
                            break;
                        }
                        cursor = getContentResolver().query(Uri.parse(nextUri), null, null, null, null);
                    } while (cursor != null && cursor.moveToFirst());
                }
            }

            byte[] rawBytes = baos.toByteArray();
            Log.d(TAG, "Total bytes read from ContentProvider: " + rawBytes.length);

            if (rawBytes.length == 0) {
                Log.w(TAG, "ContentProvider returned 0 bytes for URI: " + uriString);
                return null;
            }

            return decodeRawBytesToBitmap(rawBytes, format, width, height, stride, orientation);

        } catch (Exception e) {
            Log.e(TAG, "Failed reading image from DataWedge URI: " + uriString, e);
            return null;
        }
    }

    /**
     * Decodes raw sensor bytes (handling both compressed JPEG and uncompressed YUV / NV21) into a Bitmap.
     */
    private Bitmap decodeRawBytesToBitmap(byte[] rawBytes, String format, int width, int height, int stride, int orientation) {
        if (rawBytes == null || rawBytes.length == 0) return null;

        Bitmap bitmap = null;

        // If the format is YUV (standard from AC670 sensor: 2048x1280 YUV420/NV21)
        if ("YUV".equalsIgnoreCase(format)) {
            try {
                Log.d(TAG, "Converting YUV buffer (" + rawBytes.length + " bytes) to JPEG Bitmap (" + width + "x" + height + ")");
                YuvImage yuvImage = new YuvImage(rawBytes, ImageFormat.NV21, width, height, new int[]{stride, stride});
                ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
                yuvImage.compressToJpeg(new Rect(0, 0, width, height), 90, jpegOut);
                byte[] jpegBytes = jpegOut.toByteArray();
                bitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
            } catch (Exception yuvEx) {
                Log.e(TAG, "YuvImage conversion failed, trying standard decoder", yuvEx);
            }
        }

        // Standard JPEG/PNG fallback
        if (bitmap == null) {
            bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length);
        }

        // Handle image rotation if needed
        if (bitmap != null && orientation != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(orientation);
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        }

        return bitmap;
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



