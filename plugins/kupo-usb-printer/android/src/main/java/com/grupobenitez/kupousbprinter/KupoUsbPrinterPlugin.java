package com.grupobenitez.kupousbprinter;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * KupoUsbPrinter — Impresión por cable USB (host/OTG) para impresoras
 * térmicas ESC/POS en KUPO POS. Preparado 2026-12-06 para la tablet de
 * Jonuta (AUMI C11 HD, Android 15): la POS-5890A se desconecta por
 * Bluetooth una y otra vez y Lalo ordenó pasarla a cable USB.
 *
 * Es el espejo USB del plugin KupoBtPrinter (SPP): los bytes ESC/POS que
 * genera app.html (ticketESCPosBytes / corteESCPosBytes) son EXACTAMENTE
 * los mismos; solo cambia el transporte (bulk USB en vez de socket
 * Bluetooth). La app manda los bytes en base64, igual que por Bluetooth.
 *
 * Detección genérica a propósito: el VID/PID exacto de la POS-5890A no se
 * sabe sin el aparato físico. listDevices() devuelve TODOS los USB con
 * sus VID/PID y si tienen endpoint bulk OUT; connect() acepta el
 * dispositivo por VID/PID guardado o, si no hay nada guardado, el primer
 * USB con bulk OUT (la impresora suele ser el único). La primera vez se
 * pide el permiso USB de Android (diálogo del sistema) y queda concedido
 * para ese aparato.
 *
 * GOTCHAS de Android 12+ (API 31) que ya van contemplados:
 * - UsbManager.requestPermission() EXIGE un PendingIntent MUTABLE
 *   (FLAG_MUTABLE): el sistema rellena el extra del dispositivo. Con
 *   FLAG_IMMUTABLE la petición falla.
 * - registerReceiver() en API 33+ exige declarar RECEIVER_NOT_EXPORTED.
 *
 * El cable es USB-A (hub) a USB-B (impresora). La impresora trae su
 * propio alimentador, así que no depende de la corriente del hub.
 */
@CapacitorPlugin(name = "KupoUsbPrinter")
public class KupoUsbPrinterPlugin extends Plugin {

    private static final String ACTION_USB_PERMISSION = "com.grupobenitez.kupopos.USB_PERMISSION";
    private static final int BULK_CHUNK = 1024;
    private static final int BULK_TIMEOUT_MS = 5000;
    private static final int PERMISSION_TIMEOUT_MS = 60000;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private UsbManager usbManager;
    private UsbDeviceConnection connection;
    private UsbEndpoint endpointOut;
    private UsbInterface claimedInterface;
    private UsbDevice connectedDevice;

    private BroadcastReceiver permissionReceiver;
    private BroadcastReceiver detachReceiver;
    private PluginCall pendingPermissionCall;
    private UsbDevice pendingPermissionDevice;
    private boolean receiversRegistered = false;

    /** Interfaz + endpoint bulk OUT donde se escriben los bytes ESC/POS. */
    private static class BulkOut {
        final UsbInterface iface;
        final UsbEndpoint endpoint;
        BulkOut(UsbInterface i, UsbEndpoint e) {
            iface = i;
            endpoint = e;
        }
    }

    @Override
    public void load() {
        Context ctx = getContext();
        if (ctx == null) return;
        usbManager = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);

        permissionReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (!ACTION_USB_PERMISSION.equals(intent.getAction())) return;
                PluginCall call = pendingPermissionCall;
                UsbDevice dev = pendingPermissionDevice;
                pendingPermissionCall = null;
                pendingPermissionDevice = null;
                if (call == null || dev == null) return;
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (granted) {
                    JSObject ret = deviceInfo(dev);
                    ret.put("granted", true);
                    call.resolve(ret);
                } else {
                    call.reject("permiso USB denegado para la impresora");
                }
            }
        };

        detachReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (!UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())) return;
                UsbDevice d;
                if (Build.VERSION.SDK_INT >= 33) {
                    d = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class);
                } else {
                    d = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                }
                if (d != null && connectedDevice != null
                        && d.getDeviceName().equals(connectedDevice.getDeviceName())) {
                    closeQuietly();
                }
            }
        };

        registerReceivers(ctx);
    }

    private void registerReceivers(Context ctx) {
        if (receiversRegistered) return;
        IntentFilter permFilter = new IntentFilter(ACTION_USB_PERMISSION);
        IntentFilter detachFilter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(permissionReceiver, permFilter, Context.RECEIVER_NOT_EXPORTED);
            ctx.registerReceiver(detachReceiver, detachFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            ctx.registerReceiver(permissionReceiver, permFilter);
            ctx.registerReceiver(detachReceiver, detachFilter);
        }
        receiversRegistered = true;
    }

    /** Busca el endpoint bulk OUT de un aparato. Prefiere la interfaz de
     *  clase impresora (7); si la térmica genérica reporta clase del
     *  fabricante (como pasa con algunas POS-80), acepta cualquier
     *  interfaz con bulk OUT. Es el mismo criterio que el cajón por
     *  WebUSB (v272) en la PC. */
    private BulkOut findBulkOut(UsbDevice d) {
        BulkOut fallback = null;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface iface = d.getInterface(i);
            for (int e = 0; e < iface.getEndpointCount(); e++) {
                UsbEndpoint ep = iface.getEndpoint(e);
                if (ep.getDirection() == UsbConstants.USB_DIR_OUT
                        && ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    BulkOut found = new BulkOut(iface, ep);
                    if (iface.getInterfaceClass() == UsbConstants.USB_CLASS_PRINTER) return found;
                    if (fallback == null) fallback = found;
                }
            }
        }
        return fallback;
    }

    private boolean hasPrinterClassInterface(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            if (d.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_PRINTER) return true;
        }
        return false;
    }

    private JSObject deviceInfo(UsbDevice d) {
        JSObject o = new JSObject();
        o.put("name", d.getDeviceName());
        o.put("vendorId", d.getVendorId());
        o.put("productId", d.getProductId());
        o.put("productName", d.getProductName() != null ? d.getProductName() : "");
        o.put("manufacturerName", d.getManufacturerName() != null ? d.getManufacturerName() : "");
        o.put("hasBulkOut", findBulkOut(d) != null);
        o.put("isPrinterClass", hasPrinterClassInterface(d));
        return o;
    }

    /** Con VID/PID (>0) busca ese aparato exacto; con 0/0 devuelve el
     *  primer USB con bulk OUT (la impresora suele ser el único). */
    private UsbDevice findDevice(int vendorId, int productId) {
        if (usbManager == null) return null;
        HashMap<String, UsbDevice> devices = usbManager.getDeviceList();
        if (devices == null) return null;
        for (UsbDevice d : devices.values()) {
            if (vendorId > 0 && productId > 0) {
                if (d.getVendorId() == vendorId && d.getProductId() == productId) return d;
            } else if (findBulkOut(d) != null) {
                return d;
            }
        }
        return null;
    }

    @PluginMethod
    public void listDevices(PluginCall call) {
        executor.execute(() -> {
            if (usbManager == null) {
                call.reject("este aparato no tiene USB host (OTG)");
                return;
            }
            JSArray devices = new JSArray();
            HashMap<String, UsbDevice> map = usbManager.getDeviceList();
            if (map != null) {
                for (UsbDevice d : map.values()) {
                    devices.put(deviceInfo(d));
                }
            }
            JSObject ret = new JSObject();
            ret.put("devices", devices);
            call.resolve(ret);
        });
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        Integer vendorId = call.getInt("vendorId", 0);
        Integer productId = call.getInt("productId", 0);
        executor.execute(() -> {
            if (usbManager == null) {
                call.reject("este aparato no tiene USB host (OTG)");
                return;
            }
            UsbDevice device = findDevice(vendorId != null ? vendorId : 0,
                    productId != null ? productId : 0);
            if (device == null) {
                call.reject("no se encontró ninguna impresora USB conectada");
                return;
            }
            if (usbManager.hasPermission(device)) {
                JSObject ret = deviceInfo(device);
                ret.put("granted", true);
                call.resolve(ret);
                return;
            }
            if (pendingPermissionCall != null) {
                call.reject("ya hay una petición de permiso USB en curso");
                return;
            }
            pendingPermissionCall = call;
            pendingPermissionDevice = device;
            Intent intent = new Intent(ACTION_USB_PERMISSION);
            intent.setPackage(getContext().getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                // OBLIGATORIO en Android 12+: el sistema rellena el extra
                // del dispositivo; con FLAG_IMMUTABLE la petición falla.
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(getContext(), 0, intent, flags);
            usbManager.requestPermission(device, pi);
            // Si el usuario no responde al diálogo en 60 s, se libera la
            // llamada pendiente para no dejarla colgada.
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (pendingPermissionCall == call) {
                    pendingPermissionCall = null;
                    pendingPermissionDevice = null;
                    call.reject("permiso USB sin respuesta (tiempo agotado)");
                }
            }, PERMISSION_TIMEOUT_MS);
        });
    }

    @PluginMethod
    public void connect(PluginCall call) {
        Integer vendorId = call.getInt("vendorId", 0);
        Integer productId = call.getInt("productId", 0);
        executor.execute(() -> {
            if (usbManager == null) {
                call.reject("este aparato no tiene USB host (OTG)");
                return;
            }
            UsbDevice device = findDevice(vendorId != null ? vendorId : 0,
                    productId != null ? productId : 0);
            if (device == null) {
                call.reject("no se encontró ninguna impresora USB conectada");
                return;
            }
            if (!usbManager.hasPermission(device)) {
                call.reject("sin permiso USB: toca Conectar impresora USB y acepta el permiso");
                return;
            }
            BulkOut bulk = findBulkOut(device);
            if (bulk == null) {
                call.reject("la impresora USB no tiene endpoint de escritura (bulk OUT)");
                return;
            }
            try {
                closeQuietly();
                UsbDeviceConnection conn = usbManager.openDevice(device);
                if (conn == null) {
                    call.reject("Android no pudo abrir la impresora USB");
                    return;
                }
                // force=true: si otro driver la tiene tomada, se reclama
                // igual (en Android no hay driver de kernel para térmicas).
                if (!conn.claimInterface(bulk.iface, true)) {
                    try { conn.close(); } catch (Exception ignored) {}
                    call.reject("no se pudo reclamar la interfaz USB de la impresora");
                    return;
                }
                connection = conn;
                endpointOut = bulk.endpoint;
                claimedInterface = bulk.iface;
                connectedDevice = device;
                JSObject ret = deviceInfo(device);
                call.resolve(ret);
            } catch (Exception e) {
                closeQuietly();
                String detalle = e.getMessage() != null ? e.getMessage() : "";
                call.reject("no se pudo conectar a la impresora USB"
                        + (detalle.isEmpty() ? "" : " (" + detalle + ")"));
            }
        });
    }

    @PluginMethod
    public void isConnected(PluginCall call) {
        JSObject ret = new JSObject();
        boolean connected = connection != null && endpointOut != null && connectedDevice != null;
        ret.put("connected", connected);
        if (connected) {
            ret.put("name", connectedDevice.getProductName() != null
                    ? connectedDevice.getProductName() : "Impresora USB");
            ret.put("vendorId", connectedDevice.getVendorId());
            ret.put("productId", connectedDevice.getProductId());
        }
        call.resolve(ret);
    }

    @PluginMethod
    public void write(PluginCall call) {
        String data = call.getString("data");
        if (data == null) {
            call.reject("falta el ticket");
            return;
        }
        executor.execute(() -> {
            try {
                if (connection == null || endpointOut == null) {
                    call.reject("impresora USB no conectada");
                    return;
                }
                byte[] bytes = Base64.decode(data, Base64.DEFAULT);
                int off = 0;
                while (off < bytes.length) {
                    int n = Math.min(BULK_CHUNK, bytes.length - off);
                    int written = connection.bulkTransfer(endpointOut, bytes, off, n, BULK_TIMEOUT_MS);
                    if (written < 0) {
                        call.reject("la impresora USB no aceptó los datos (bulkTransfer " + written + ")");
                        return;
                    }
                    off += written;
                }
                call.resolve();
            } catch (Exception e) {
                call.reject("no se pudo escribir en la impresora USB");
            }
        });
    }

    @PluginMethod
    public void disconnect(PluginCall call) {
        executor.execute(() -> {
            closeQuietly();
            call.resolve();
        });
    }

    private void closeQuietly() {
        try {
            if (connection != null && claimedInterface != null) {
                connection.releaseInterface(claimedInterface);
            }
        } catch (Exception ignored) {}
        try {
            if (connection != null) connection.close();
        } catch (Exception ignored) {}
        connection = null;
        endpointOut = null;
        claimedInterface = null;
        connectedDevice = null;
    }

    @Override
    protected void handleOnDestroy() {
        Context ctx = getContext();
        if (ctx != null && receiversRegistered) {
            try { ctx.unregisterReceiver(permissionReceiver); } catch (Exception ignored) {}
            try { ctx.unregisterReceiver(detachReceiver); } catch (Exception ignored) {}
            receiversRegistered = false;
        }
        executor.execute(this::closeQuietly);
    }
}
