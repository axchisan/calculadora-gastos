import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/dinero.dart';
import '../../../core/formato.dart';
import '../../../core/tema.dart';
import '../../../datos/cliente_api.dart';
import '../../../datos/repositorio_deudas.dart';
import '../../../dominio/cuentas_y_sueldo.dart';
import '../../../dominio/modelos.dart';
import '../../../estado/cuentas.dart';
import '../../../estado/deudas.dart';
import '../../../estado/mes.dart';
import 'formulario_deuda.dart';
import '../../comun/deshacer.dart';
import '../../comun/selector_cuenta.dart';

/// Detalle de una deuda con su historial de abonos.
class DetalleDeuda extends ConsumerStatefulWidget {
  const DetalleDeuda({required this.deuda, super.key});

  final Deuda deuda;

  @override
  ConsumerState<DetalleDeuda> createState() => _DetalleDeudaState();
}

class _DetalleDeudaState extends ConsumerState<DetalleDeuda> {
  late Future<List<AbonoDeuda>> _abonos;

  @override
  void initState() {
    super.initState();
    _abonos = ref.read(deudasProvider.notifier).abonos(widget.deuda.id);
  }

  @override
  Widget build(BuildContext context) {
    final deuda = widget.deuda;
    final esquema = Theme.of(context).colorScheme;
    final textos = Theme.of(context).textTheme;

    return DraggableScrollableSheet(
      initialChildSize: 0.7,
      minChildSize: 0.4,
      maxChildSize: 0.95,
      expand: false,
      builder: (context, scroll) => ListView(
        controller: scroll,
        padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
        children: [
          Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      deuda.acreedor,
                      style: textos.titleLarge?.copyWith(
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    Text(
                      deuda.tipo.etiqueta,
                      style: textos.bodySmall?.copyWith(
                        color: esquema.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Text(
                    Formato.dinero(deuda.saldo),
                    style: textos.titleLarge?.copyWith(
                      fontWeight: FontWeight.w700,
                      color: deuda.activa ? Tema.negativo : Tema.positivo,
                    ),
                  ),
                  Text(
                    '${deuda.porcentajePagado.toStringAsFixed(0)}% pagado',
                    style: textos.labelSmall,
                  ),
                ],
              ),
            ],
          ),

          if (deuda.tasaInteresMensual != null &&
              deuda.tasaInteresMensual! > 0) ...[
            const SizedBox(height: 16),
            Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: Tema.pendiente.withValues(alpha: 0.1),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Row(
                children: [
                  const Icon(
                    Icons.trending_up,
                    size: 18,
                    color: Tema.pendiente,
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      'Al ${deuda.tasaInteresMensual}% mensual, este saldo genera '
                      '${Formato.dinero(deuda.interesMensualEstimado ?? 0)} de interés '
                      'cada mes que no lo pagues.',
                      style: textos.bodySmall,
                    ),
                  ),
                ],
              ),
            ),
          ],

          const SizedBox(height: 20),
          Row(
            children: [
              if (deuda.activa)
                Expanded(
                  child: FilledButton.icon(
                    onPressed: () => _abonar(context),
                    icon: const Icon(Icons.payments_outlined),
                    label: Text(widget.deuda.aFavor ? 'Me pagó' : 'Abonar'),
                  ),
                ),
              if (deuda.activa) const SizedBox(width: 10),
              Expanded(
                child: FilledButton.tonalIcon(
                  onPressed: () => _editar(context),
                  icon: const Icon(Icons.edit_outlined),
                  label: const Text('Editar'),
                ),
              ),
            ],
          ),

          const SizedBox(height: 24),
          Text('Historial', style: textos.titleSmall),
          const SizedBox(height: 8),

          FutureBuilder<List<AbonoDeuda>>(
            future: _abonos,
            builder: (context, snapshot) {
              if (snapshot.connectionState != ConnectionState.done) {
                return const Padding(
                  padding: EdgeInsets.all(20),
                  child: Center(child: CircularProgressIndicator()),
                );
              }
              final abonos = snapshot.data ?? const [];
              if (abonos.isEmpty) {
                return Padding(
                  padding: const EdgeInsets.symmetric(vertical: 20),
                  child: Text(
                    'Aún no has abonado nada',
                    style: textos.bodySmall?.copyWith(
                      color: esquema.onSurfaceVariant,
                    ),
                  ),
                );
              }
              return Column(
                children: [
                  for (final abono in abonos)
                    ListTile(
                      contentPadding: EdgeInsets.zero,
                      leading: const Icon(
                        Icons.arrow_downward,
                        color: Tema.positivo,
                        size: 20,
                      ),
                      title: Text(Formato.dinero(abono.monto)),
                      subtitle: Text(
                        abono.nota ?? Formato.fecha(abono.fecha),
                        style: textos.bodySmall,
                      ),
                      trailing: IconButton(
                        icon: const Icon(Icons.delete_outline, size: 20),
                        tooltip: 'Eliminar y devolver al saldo',
                        onPressed: () => _eliminarAbono(context, abono.id),
                      ),
                    ),
                ],
              );
            },
          ),

          const Divider(height: 32),
          TextButton.icon(
            onPressed: () => _eliminarDeuda(context),
            icon: const Icon(Icons.delete_outline, color: Tema.negativo),
            label: const Text(
              'Eliminar esta deuda',
              style: TextStyle(color: Tema.negativo),
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _abonar(BuildContext context) async {
    final campo = TextEditingController();
    var imputarAlMes = true;
    final cuentas = ref.read(cuentasActivasProvider);
    var cuenta = cuentaPrincipal(cuentas);

    final resultado = await showDialog<(double, bool, Cuenta?)>(
      context: context,
      builder: (contexto) => StatefulBuilder(
        builder: (contexto, setEstado) => AlertDialog(
          title: Text(
            widget.deuda.aFavor
                ? 'Registrar lo que te pagó'
                : 'Registrar abono',
          ),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: campo,
                autofocus: true,
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                ),
                inputFormatters: const [FormatoDeImporte()],
                decoration: InputDecoration(
                  prefixText: r'$ ',
                  helperText: widget.deuda.aFavor
                      ? 'Te debe ${Formato.dinero(widget.deuda.saldo)}'
                      : 'Debes ${Formato.dinero(widget.deuda.saldo)}',
                ),
              ),
              // La tarjeta de una billetera se paga desde la billetera; un préstamo, a veces
              // desde otro banco. Sin elegir, sale de la cuenta principal.
              if (cuentas.length > 1) ...[
                const SizedBox(height: 14),
                Align(
                  alignment: Alignment.centerLeft,
                  child: Text(
                    widget.deuda.aFavor
                        ? '¿A qué cuenta entró?'
                        : '¿De qué cuenta salió?',
                    style: Theme.of(contexto).textTheme.bodySmall,
                  ),
                ),
                const SizedBox(height: 6),
                SelectorCuenta(
                  cuentas: cuentas,
                  elegida: cuenta?.id,
                  envolver: true,
                  alElegir: (c) => setEstado(() => cuenta = c),
                ),
              ],
              const SizedBox(height: 10),
              CheckboxListTile(
                contentPadding: EdgeInsets.zero,
                value: imputarAlMes,
                onChanged: (v) => setEstado(() => imputarAlMes = v ?? true),
                title: Text(
                  widget.deuda.aFavor
                      ? 'Sumar al mes actual'
                      : 'Descontar del mes actual',
                ),
                subtitle: const Text(
                  'Si lo desmarcas, solo baja la deuda',
                  style: TextStyle(fontSize: 11.5),
                ),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(contexto),
              child: const Text('Cancelar'),
            ),
            FilledButton(
              onPressed: () {
                final valor = Dinero.interpretar(campo.text);
                if (valor != null) {
                  Navigator.pop(contexto, (valor, imputarAlMes, cuenta));
                }
              },
              child: const Text('Abonar'),
            ),
          ],
        ),
      ),
    );

    if (resultado == null || !context.mounted) return;

    final mesId = ref.read(mesProvider).valueOrNull?.resumen.mesId;
    await _ejecutar(context, () async {
      await ref
          .read(deudasProvider.notifier)
          .abonar(
            widget.deuda.id,
            monto: resultado.$1,
            mesId: resultado.$2 ? mesId : null,
            cuentaId: resultado.$3?.id,
          );
      if (context.mounted) Navigator.pop(context);
    });
  }

  Future<void> _editar(BuildContext context) async {
    final datos = await showModalBottomSheet<DatosNuevaDeuda>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      builder: (_) => FormularioDeuda(deuda: widget.deuda),
    );

    if (datos == null || !context.mounted) return;

    await _ejecutar(context, () async {
      await ref
          .read(deudasProvider.notifier)
          .actualizar(
            widget.deuda.id,
            acreedor: datos.acreedor,
            tipo: datos.tipo,
            tasaInteresMensual: datos.tasaInteres,
            cuotaSugerida: datos.cuota,
            montoOriginal: datos.monto,
          );
      if (context.mounted) Navigator.pop(context);
    });
  }

  Future<void> _eliminarAbono(BuildContext context, String abonoId) async {
    await _ejecutar(context, () async {
      await ref.read(deudasProvider.notifier).eliminarAbono(abonoId);
      if (context.mounted) Navigator.pop(context);
    });
  }

  /// Cierra el detalle y borra la deuda con opción de deshacer.
  ///
  /// Antes pedía confirmación y advertía que no había vuelta atrás. Ahora la deuda, con todo su
  /// historial de abonos, sigue intacta en el servidor hasta que vence el aviso.
  void _eliminarDeuda(BuildContext context) {
    final deudas = ref.read(deudasProvider.notifier);
    final deuda = widget.deuda;
    Navigator.pop(context);
    borrarConDeshacer(
      context,
      ref,
      id: deuda.id,
      mensaje: 'Borraste la deuda con ${deuda.acreedor}',
      borrar: () => deudas.eliminar(deuda.id),
    );
  }

  Future<void> _ejecutar(
    BuildContext context,
    Future<void> Function() accion,
  ) async {
    try {
      await accion();
    } on ErrorApi catch (e) {
      if (context.mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text(e.mensaje)));
      }
    }
  }
}
