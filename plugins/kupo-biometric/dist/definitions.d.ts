export interface KupoBiometricPlugin {
    disponible(): Promise<{ disponible: boolean; codigo: number; motivo: string }>;
    autenticar(opciones?: { titulo?: string; subtitulo?: string; textoNegativo?: string }): Promise<{ ok: boolean }>;
}
declare const KupoBiometric: KupoBiometricPlugin;
export default KupoBiometric;
