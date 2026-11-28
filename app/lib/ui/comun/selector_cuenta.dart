import 'package:flutter/material.dart';

import '../../core/tema.dart';
import '../../dominio/cuentas_y_sueldo.dart';
import 'iconos.dart';

/// Pastillas para elegir una cuenta propia: «Efectivo», «Bancolombia», «Nequi»…
///
/// [extra] va después de las cuentas (las tarjetas de crédito al pagar una compra). Con
/// [envolver] las pastillas bajan de línea; si no, la fila se desliza de lado.
class SelectorCuenta extends StatelessWidget {
  const SelectorCuenta({
    required this.cuentas,
    required this.elegida,
    required this.alElegir,
    this.excluir,
    this.extra = const [],
    this.envolver = false,
    super.key,
  });

  final List<Cuenta> cuentas;

  /// Identificador de la cuenta marcada; nulo si no hay ninguna.
  final String? elegida;
  final ValueChanged<Cuenta> alElegir;

  /// Una cuenta que no se ofrece (la de origen, al elegir el destino de un traslado).
  final String? excluir;
  final List<Widget> extra;
  final bool envolver;

  @override
  Widget build(BuildContext context) {
    final c = context.colores;
    final pastillas = <Widget>[
      for (final cuenta in cuentas)
        if (cuenta.id != excluir)
          ChoiceChip(
            avatar: Icon(
              Iconos.deCuenta(cuenta.tipo),
              size: 18,
              color: elegida == cuenta.id ? c.sobreAcento : c.tinta2,
            ),
            label: Text(cuenta.nombre),
            selected: elegida == cuenta.id,
            showCheckmark: false,
            onSelected: (_) => alElegir(cuenta),
          ),
      ...extra,
    ];
    if (envolver) {
      return Wrap(
        spacing: Espacio.s,
        runSpacing: Espacio.s,
        children: pastillas,
      );
    }
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: Row(
        children: [
          for (var i = 0; i < pastillas.length; i++) ...[
            if (i > 0) const SizedBox(width: Espacio.s),
            pastillas[i],
          ],
        ],
      ),
    );
  }
}
