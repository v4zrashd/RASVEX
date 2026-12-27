package com.rashd.rasvex;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.FileReader;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Collects device diagnostics used in the system prompt and the device_info tool.
 */
public class DeviceInfo {

    public static String basic(Context c) {
        return Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + "), Android "
                + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "); root "
                + (RootShell.isRootAvailable() ? "available" : "not available");
    }

    public static String full(Context c, Prefs prefs) {
        StringBuilder sb = new StringBuilder();
        sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ")
                .append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Build: ").append(Build.DISPLAY).append("\n");
        boolean root = RootShell.isRootAvailable();
        sb.append("Root: ").append(root ? "available (su works)" : "not available")
                .append("; root mode in app: ").append(prefs.isRootEnabled() ? "enabled" : "disabled").append("\n");

        // Uptime
        long up = SystemClock.elapsedRealtime() / 1000L;
        sb.append(String.format(Locale.US, "Uptime: %dh %02dm %02ds%n", up / 3600, (up % 3600) / 60, up % 60));

        // Battery
        try {
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                int pct = scale > 0 ? Math.round(level * 100f / scale) : level;
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
                sb.append("Battery: ").append(pct).append("%, ")
                        .append(charging ? "charging/full" : "discharging")
                        .append(", ").append(String.format(Locale.US, "%.1f°C", temp / 10f)).append("\n");
            }
        } catch (Exception ignored) {
        }

        // Memory
        try {
            long total = 0, avail = 0;
            try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("MemTotal:")) total = parseKb(line);
                    else if (line.startsWith("MemAvailable:")) avail = parseKb(line);
                }
            }
            if (total > 0) {
                sb.append(String.format(Locale.US, "RAM: %.2f GB total, %.2f GB available%n",
                        total / 1048576.0, avail / 1048576.0));
            }
        } catch (Exception ignored) {
        }

        // Storage
        try {
            StatFs data = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            StatFs sd = new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
            sb.append(String.format(Locale.US, "Data storage: %.1f GB free / %.1f GB total%n",
                    data.getAvailableBytes() / 1073741824.0, data.getTotalBytes() / 1073741824.0));
            sb.append(String.format(Locale.US, "Shared storage (/sdcard): %.1f GB free / %.1f GB total%n",
                    sd.getAvailableBytes() / 1073741824.0, sd.getTotalBytes() / 1073741824.0));
        } catch (Exception ignored) {
        }

        // Network
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Network n = cm.getActiveNetwork();
                NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
                if (caps == null) {
                    sb.append("Network: offline\n");
                } else {
                    StringBuilder tr = new StringBuilder();
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) tr.append("wifi ");
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) tr.append("cellular ");
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) tr.append("ethernet ");
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) tr.append("vpn ");
                    boolean internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                    sb.append("Network: ").append(tr.toString().trim().isEmpty() ? "connected" : tr.toString().trim())
                            .append(internet ? " (internet)" : " (no internet capability)").append("\n");
                }
            }
        } catch (Exception ignored) {
        }

        // IP addresses
        try {
            StringBuilder ips = new StringBuilder();
            List<NetworkInterface> ifs = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface nif : ifs) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (java.net.InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr.isLoopbackAddress() || addr.isLinkLocalAddress()) continue;
                    if (ips.length() > 0) ips.append(", ");
                    ips.append(nif.getName()).append("=").append(addr.getHostAddress());
                }
            }
            if (ips.length() > 0) sb.append("IPs: ").append(ips).append("\n");
        } catch (Exception ignored) {
        }

        sb.append("Files: shared storage is /sdcard; Termux home (if installed) is /data/data/com.termux/files/home.\n");
        return sb.toString().trim();
    }

    private static long parseKb(String line) {
        try {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2) return Long.parseLong(parts[1]) * 1024L;
        } catch (Exception ignored) {
        }
        return 0;
    }
}
