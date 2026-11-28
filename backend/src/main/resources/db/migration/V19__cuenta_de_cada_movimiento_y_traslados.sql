-- De qué cuenta sale o a cuál entra cada cosa, y la plata que se mueve entre cuentas propias.
--
-- Antes la app suponía la cuenta: una compra en efectivo bajaba el efectivo y todo lo demás
-- (ingresos, pagos de gastos) iba al primer banco. Un ingreso en efectivo acababa sumado al banco
-- y había que corregir los saldos a mano. Ahora cada ingreso, compra y pago de gasto puede decir
-- su cuenta; lo que no la dice sigue la regla de antes.
ALTER TABLE incomes ADD COLUMN cuenta_id uuid REFERENCES accounts (id) ON DELETE SET NULL;
ALTER TABLE purchases ADD COLUMN cuenta_id uuid REFERENCES accounts (id) ON DELETE SET NULL;
ALTER TABLE expenses ADD COLUMN cuenta_id uuid REFERENCES accounts (id) ON DELETE SET NULL;

-- Sacar del cajero, consignar el efectivo o pasar de un banco a una billetera: no es gasto ni
-- ingreso, el disponible no cambia, solo dónde está la plata.
CREATE TABLE transfers (
    id         uuid PRIMARY KEY,
    user_id    uuid          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    origen_id  uuid          NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    destino_id uuid          NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    monto      numeric(14,2) NOT NULL,
    fecha      date          NOT NULL,
    nota       varchar(500),
    created_at timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_transfers_monto CHECK (monto > 0),
    CONSTRAINT ck_transfers_cuentas CHECK (origen_id <> destino_id)
);
CREATE INDEX ix_transfers_usuario_fecha ON transfers (user_id, fecha);

-- La bandeja puede registrar el pago de un gasto que ya existía y un traslado entre cuentas.
ALTER TABLE detection_rules DROP CONSTRAINT ck_detection_rules_destino;
ALTER TABLE detection_rules ADD CONSTRAINT ck_detection_rules_destino CHECK (destino IS NULL
    OR destino IN ('GASTO', 'COMPRA', 'INGRESO', 'ABONO', 'PAGO', 'TRASLADO'));

-- Lo que va entre cuentas del mismo titular ya no se descarta: se propone como traslado, para
-- que el saldo de cada cuenta siga a la plata.
UPDATE detection_rules SET accion = 'SUGERIR', destino = 'TRASLADO'
 WHERE nombre = 'Entre tus cuentas' AND accion = 'DESCARTAR';
