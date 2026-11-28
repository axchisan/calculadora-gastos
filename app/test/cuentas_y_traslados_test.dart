import 'package:calculadora_gastos/datos/repositorio_traslados.dart';
import 'package:calculadora_gastos/dominio/cuentas_y_sueldo.dart';
import 'package:calculadora_gastos/dominio/detectados.dart';
import 'package:calculadora_gastos/dominio/movimientos.dart';
import 'package:flutter_test/flutter_test.dart';

/// Cuentas de prueba con nombres inventados.
Cuenta _cuenta(
  String id,
  String nombre,
  TipoCuenta tipo, {
  bool activa = true,
}) => Cuenta(
  id: id,
  nombre: nombre,
  tipo: tipo,
  saldo: 0,
  saldoAl: DateTime(2026, 8, 1),
  activa: activa,
);

void main() {
  final efectivo = _cuenta('e', 'Efectivo', TipoCuenta.efectivo);
  final billetera = _cuenta('n', 'Billetera', TipoCuenta.billetera);
  final banco = _cuenta('b', 'Banco', TipoCuenta.banco);

  group('Cuenta principal y efectivo', () {
    test('la principal es el primer banco activo', () {
      expect(cuentaPrincipal([efectivo, billetera, banco])?.id, 'b');
    });

    test('sin bancos, la primera que no sea efectivo', () {
      expect(cuentaPrincipal([efectivo, billetera])?.id, 'n');
      expect(cuentaPrincipal([efectivo]), isNull);
    });

    test('una cuenta inactiva no cuenta', () {
      final cerrada = _cuenta('x', 'Viejo', TipoCuenta.banco, activa: false);
      expect(cuentaPrincipal([cerrada, banco])?.id, 'b');
      expect(cuentaDeEfectivo([billetera, efectivo])?.id, 'e');
    });
  });

  group('Traslados', () {
    test('cada traslado tiene un nombre que se entiende', () {
      expect(RepositorioTraslados.titulo(banco, efectivo), 'Sacaste efectivo');
      expect(
        RepositorioTraslados.titulo(efectivo, banco),
        'Consignaste efectivo',
      );
      expect(RepositorioTraslados.titulo(banco, billetera), 'A Billetera');
    });

    test('se ve en la lista pero no entra, no sale ni cuenta en el día', () {
      final datos = MovimientosDelMes.deJson({
        'mesId': 'm',
        'periodo': '2026-08',
        'entro': 0,
        'salio': 5000,
        'queda': -5000,
        'porPagar': <dynamic>[],
        'movimientos': [
          {
            'tipo': 'TRASLADO',
            'id': 't',
            'fecha': '2026-08-13',
            'titulo': 'Sacaste efectivo',
            'categoria': 'TRASLADO',
            'monto': 100000,
            'cuenta': false,
            'detalle': 'Banco → Efectivo',
          },
          {
            'tipo': 'COMPRA',
            'id': 'c',
            'fecha': '2026-08-13',
            'titulo': 'Almuerzo',
            'categoria': 'ALIMENTACION',
            'monto': -5000,
            'cuenta': true,
            'detalle': 'Efectivo',
            'cuentaId': 'e',
          },
        ],
      });
      final traslado = datos.movimientos.first;
      expect(traslado.esTraslado, isTrue);
      expect(traslado.entra, isFalse);
      expect(traslado.etiquetaCategoria, 'Entre tus cuentas');
      expect(datos.movimientos.last.cuentaId, 'e');

      expect(datos.porDia().single.movimientos, hasLength(2));
      expect(datos.porDia().single.neto, -5000);
      expect(datos.porDia(filtro: FiltroMovimientos.entradas), isEmpty);
      expect(
        datos.porDia(filtro: FiltroMovimientos.salidas).single.movimientos,
        hasLength(1),
      );
    });
  });

  group('Por revisar', () {
    Detectado detectado(
      String destino, {
      double monto = -27000,
      String? objetivo,
    }) => Detectado.deJson({
      'id': 'd',
      'origen': 'SMS',
      'monto': monto,
      'fecha': '2026-08-20',
      'estado': 'PENDIENTE',
      'sugerenciaDestino': destino,
      'sugerenciaObjetivo': objetivo,
      'cuentaId': 'b',
      'cuentaNombre': 'Banco',
    });

    test('el pago de un gasto ya está listo si sabe cuál', () {
      expect(detectado('PAGO', objetivo: 'g').listoParaAceptar, isTrue);
      expect(detectado('PAGO').listoParaAceptar, isFalse);
      expect(
        detectado('PAGO', monto: 27000, objetivo: 'g').listoParaAceptar,
        isFalse,
      );
    });

    test('un traslado está listo si sabe la otra cuenta', () {
      final d = detectado('TRASLADO', objetivo: 'e');
      expect(d.sugerenciaDestino, DestinoDetectado.traslado);
      expect(d.listoParaAceptar, isTrue);
      expect(d.cuentaNombre, 'Banco');
      expect(detectado('TRASLADO').listoParaAceptar, isFalse);
    });
  });
}
