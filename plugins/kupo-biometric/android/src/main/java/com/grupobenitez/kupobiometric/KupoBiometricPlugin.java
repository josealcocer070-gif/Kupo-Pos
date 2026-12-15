package com.grupobenitez.kupobiometric;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.DialogInterface;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Build;
import android.os.CancellationSignal;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.concurrent.Executor;

/**
 * KupoBiometric — desbloqueo con huella dactilar en KUPO POS móvil
 * (Lalo 2026-12-15, vista previa aprobada).
 *
 * Solo app instalada Android 9+ (API 28+), con el BiometricPrompt del
 * propio sistema, sin librerías externas: en web/iPhone este plugin no
 * existe y el login sigue con PIN como siempre. La huella nunca sale
 * del celular: Android solo responde sí/no; KUPO POS no ve, no guarda
 * ni sube ninguna huella. El PIN de 6 dígitos queda siempre como
 * respaldo (botón negativo "Usar PIN" en la ventana del sistema).
 * Es entrada rápida a un turno ya activado con PIN, no sustituye al PIN
 * para activar la huella ni para cambiar de licencia.
 */
@CapacitorPlugin(name = "KupoBiometric")
public class KupoBiometricPlugin extends Plugin {

    /** ¿Este celular puede desbloquear con huella ahora mismo?
     *  codigo: 0 = sí; 11 = sin huella registrada; 12 = sin lector;
     *  1 = lector no disponible por ahora; -1 = Android muy viejo. */
    @SuppressLint({"NewApi", "MissingPermission"})
    @PluginMethod
    public void disponible(PluginCall call) {
        int codigo;
        String motivo;
        if (Build.VERSION.SDK_INT < 28) {
            codigo = -1;
            motivo = "android_viejo";
        } else if (Build.VERSION.SDK_INT >= 29) {
            BiometricManager bm = (BiometricManager) getContext()
                    .getSystemService(Context.BIOMETRIC_SERVICE);
            codigo = (bm == null) ? BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
                    : bm.canAuthenticate();
            switch (codigo) {
                case BiometricManager.BIOMETRIC_SUCCESS:
                    motivo = "listo";
                    break;
                case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                    motivo = "sin_huella_registrada";
                    break;
                case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE:
                    motivo = "sin_lector";
                    break;
                case BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE:
                    motivo = "lector_no_disponible";
                    break;
                default:
                    motivo = "no_disponible";
                    break;
            }
        } else {
            // Android 9: todavía no existe BiometricManager (llegó en 10).
            @SuppressWarnings("deprecation")
            FingerprintManager fm = (FingerprintManager) getContext()
                    .getSystemService(Context.FINGERPRINT_SERVICE);
            if (fm == null || !fm.isHardwareDetected()) {
                codigo = 12;
                motivo = "sin_lector";
            } else if (!fm.hasEnrolledFingerprints()) {
                codigo = 11;
                motivo = "sin_huella_registrada";
            } else {
                codigo = 0;
                motivo = "listo";
            }
        }
        JSObject ret = new JSObject();
        ret.put("disponible", codigo == 0);
        ret.put("codigo", codigo);
        ret.put("motivo", motivo);
        call.resolve(ret);
    }

    /** Muestra la ventana de huella del sistema. Resuelve {ok:true} solo
     *  si la huella coincide; cualquier cancelación o fallo rechaza con
     *  código para que la app caiga al PIN. */
    @SuppressLint({"NewApi", "MissingPermission"})
    @PluginMethod
    public void autenticar(final PluginCall call) {
        if (Build.VERSION.SDK_INT < 28) {
            call.reject("La huella necesita Android 9 o más nuevo.", "android_viejo");
            return;
        }
        final String titulo = call.getString("titulo", "Desbloquear KUPO POS");
        final String subtitulo = call.getString("subtitulo",
                "Toca el lector de huella para entrar a tu turno");
        final String textoNegativo = call.getString("textoNegativo", "Usar PIN");
        if (getActivity() == null) {
            call.reject("La huella solo funciona dentro de la app instalada.",
                    "sin_actividad");
            return;
        }
        final boolean[] respondido = {false};
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Executor executor = new Executor() {
                        @Override
                        public void execute(Runnable comando) {
                            getActivity().runOnUiThread(comando);
                        }
                    };
                    BiometricPrompt prompt = new BiometricPrompt.Builder(getContext())
                            .setTitle(titulo)
                            .setSubtitle(subtitulo)
                            .setNegativeButton(textoNegativo, executor,
                                    new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dialogo, int cual) {
                                            if (!respondido[0]) { respondido[0] = true; call.reject("Usar PIN", "biometric_13"); }
                                        }
                                    })
                            .build();
                    prompt.authenticate(new CancellationSignal(), executor,
                            new BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(
                                        BiometricPrompt.AuthenticationResult resultado) {
                                    if (respondido[0]) return;
                                    respondido[0] = true;
                                    JSObject ret = new JSObject();
                                    ret.put("ok", true);
                                    call.resolve(ret);
                                }

                                @Override
                                public void onAuthenticationError(int errorCode,
                                        CharSequence errString) {
                                    if (respondido[0]) return;
                                    respondido[0] = true;
                                    call.reject(String.valueOf(errString),
                                            "biometric_" + errorCode);
                                }

                                @Override
                                public void onAuthenticationFailed() {
                                    // Huella no reconocida: el sistema deja
                                    // reintentar; no se cierra la promesa.
                                }
                            });
                } catch (Exception e) {
                    call.reject("No se pudo abrir el lector de huella.",
                            "biometric_error");
                }
            }
        });
    }
}
