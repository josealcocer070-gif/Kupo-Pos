package com.grupobenitez.kupobiometric;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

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
 * Solo app instalada Android: en web/iPhone este plugin no existe y el
 * login sigue con PIN como siempre. La huella nunca sale del celular:
 * AndroidX Biometric solo responde sí/no; KUPO POS no ve, no guarda ni
 * sube ninguna huella. El PIN de 6 dígitos queda siempre como respaldo
 * (botón negativo "Usar PIN" en la ventana del sistema).
 *
 * Se usa BIOMETRIC_WEAK para aceptar el lector de huella de celulares
 * sencillos (muchos sensores de huella se clasifican como débiles);
 * es entrada rápida a un turno ya activado con PIN, no sustituye al PIN
 * para activar la huella ni para cambiar de licencia.
 */
@CapacitorPlugin(name = "KupoBiometric")
public class KupoBiometricPlugin extends Plugin {

    private static final int AUTENTICADORES = BiometricManager.Authenticators.BIOMETRIC_WEAK;

    /** ¿Este celular puede desbloquear con huella ahora mismo?
     *  codigo es el resultado de BiometricManager.canAuthenticate:
     *  0 = sí; 11 = sin huella registrada; 12 = sin lector;
     *  1 = lector ocupado/no disponible por ahora. */
    @PluginMethod
    public void disponible(PluginCall call) {
        int codigo;
        try {
            codigo = BiometricManager.from(getContext()).canAuthenticate(AUTENTICADORES);
        } catch (Exception e) {
            codigo = BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE;
        }
        String motivo;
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
        JSObject ret = new JSObject();
        ret.put("disponible", codigo == BiometricManager.BIOMETRIC_SUCCESS);
        ret.put("codigo", codigo);
        ret.put("motivo", motivo);
        call.resolve(ret);
    }

    /** Muestra la ventana de huella del sistema. Resuelve {ok:true} solo
     *  si la huella coincide; cualquier cancelación o fallo rechaza con
     *  código (errorCode de BiometricPrompt) para que la app caiga al PIN. */
    @PluginMethod
    public void autenticar(final PluginCall call) {
        final String titulo = call.getString("titulo", "Desbloquear KUPO POS");
        final String subtitulo = call.getString("subtitulo", "Toca el lector de huella para entrar a tu turno");
        final String textoNegativo = call.getString("textoNegativo", "Usar PIN");
        if (!(getActivity() instanceof FragmentActivity)) {
            call.reject("La huella solo funciona dentro de la app instalada.", "sin_actividad");
            return;
        }
        final FragmentActivity actividad = (FragmentActivity) getActivity();
        actividad.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Executor executor = ContextCompat.getMainExecutor(actividad);
                    BiometricPrompt prompt = new BiometricPrompt(actividad, executor,
                            new BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(
                                        @NonNull BiometricPrompt.AuthenticationResult result) {
                                    JSObject ret = new JSObject();
                                    ret.put("ok", true);
                                    call.resolve(ret);
                                }

                                @Override
                                public void onAuthenticationError(int errorCode,
                                        @NonNull CharSequence errString) {
                                    call.reject(String.valueOf(errString),
                                            "biometric_" + errorCode);
                                }

                                @Override
                                public void onAuthenticationFailed() {
                                    // Huella no reconocida: el sistema deja
                                    // reintentar; no se cierra la promesa.
                                }
                            });
                    BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                            .setTitle(titulo)
                            .setSubtitle(subtitulo)
                            .setNegativeButtonText(textoNegativo)
                            .setAllowedAuthenticators(AUTENTICADORES)
                            .setConfirmationRequired(false)
                            .build();
                    prompt.authenticate(info);
                } catch (Exception e) {
                    call.reject("No se pudo abrir el lector de huella.", "biometric_error");
                }
            }
        });
    }
}
