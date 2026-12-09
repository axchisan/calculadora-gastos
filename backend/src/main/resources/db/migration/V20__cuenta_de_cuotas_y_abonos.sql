-- De qué cuenta sale la cuota de un crédito o el abono a una deuda.
--
-- La v2.5 dejó elegir la cuenta de ingresos, compras y pagos de gastos, pero las cuotas y los
-- abonos seguían saliendo siempre del primer banco. Un crédito se suele pagar desde la cuenta
-- del mismo banco (se pasa la plata y se paga desde allá), y la tarjeta de una billetera desde
-- la billetera: con la cuenta equivocada, un saldo baja de más y el otro no baja nunca.
-- Lo que no dice su cuenta sigue saliendo de la cuenta principal.
ALTER TABLE credit_installments ADD COLUMN cuenta_id uuid REFERENCES accounts (id) ON DELETE SET NULL;
ALTER TABLE debt_payments ADD COLUMN cuenta_id uuid REFERENCES accounts (id) ON DELETE SET NULL;
