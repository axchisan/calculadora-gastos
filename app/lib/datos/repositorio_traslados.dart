import '../core/identificadores.dart';
import '../dominio/cuentas_y_sueldo.dart';
import 'cliente_api.dart';
import 'cola_pendientes.dart';

/// Plata que pasa de una cuenta propia a otra: sacar del cajero, consignar el efectivo, pasar
/// del banco a la billetera. No es gasto ni ingreso: solo cambia dónde está la plata.
class RepositorioTraslados {
  const RepositorioTraslados(this._api);

  final ClienteApi _api;

  /// Lo registra. Sin conexión queda en la cola y se ve en los movimientos de [mesId].
  Future<void> crear({
    required Cuenta origen,
    required Cuenta destino,
    required double monto,
    required DateTime fecha,
    String? nota,
    String? mesId,
  }) async {
    final id = nuevoIdentificador();
    final dia = _formatear(fecha);
    await _api.publicar<Map<String, dynamic>>(
      '/api/traslados',
      cuerpo: {
        'id': id,
        'origenId': origen.id,
        'destinoId': destino.id,
        'monto': monto,
        'fecha': dia,
        'nota': ?nota,
      },
      descripcion: '${origen.nombre} → ${destino.nombre}',
      sinConexion: mesId == null
          ? null
          : Superposicion(
              ruta: '/api/meses/$mesId/movimientos',
              campoLista: 'movimientos',
              datos: {
                'tipo': 'TRASLADO',
                'id': id,
                'fecha': dia,
                'titulo': titulo(origen, destino),
                'categoria': 'TRASLADO',
                'monto': monto,
                'cuenta': false,
                'detalle': '${origen.nombre} → ${destino.nombre}',
                'notas': nota,
                '_pendiente': true,
              },
            ),
    );
  }

  Future<void> eliminar(String id) => _api.eliminar('/api/traslados/$id');

  /// Igual que en el servidor: «Sacaste efectivo», «Consignaste efectivo» o «A Nequi».
  static String titulo(Cuenta origen, Cuenta destino) {
    final aEfectivo = destino.tipo == TipoCuenta.efectivo;
    final deEfectivo = origen.tipo == TipoCuenta.efectivo;
    if (aEfectivo && !deEfectivo) return 'Sacaste efectivo';
    if (deEfectivo && !aEfectivo) return 'Consignaste efectivo';
    return 'A ${destino.nombre}';
  }

  static String _formatear(DateTime f) =>
      '${f.year.toString().padLeft(4, '0')}-'
      '${f.month.toString().padLeft(2, '0')}-'
      '${f.day.toString().padLeft(2, '0')}';
}
