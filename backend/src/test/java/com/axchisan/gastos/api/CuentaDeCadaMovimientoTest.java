package com.axchisan.gastos.api;

import com.axchisan.gastos.repositorio.CompraRepository;
import com.axchisan.gastos.repositorio.CuentaRepository;
import com.axchisan.gastos.repositorio.MesPresupuestalRepository;
import com.axchisan.gastos.repositorio.MovimientoDetectadoRepository;
import com.axchisan.gastos.repositorio.RefreshTokenRepository;
import com.axchisan.gastos.repositorio.ReglaDeteccionRepository;
import com.axchisan.gastos.repositorio.TrasladoRepository;
import com.axchisan.gastos.repositorio.UsuarioRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * De qué cuenta sale o a cuál entra cada cosa, los traslados entre cuentas propias y lo que la
 * bandeja hace con ellos. Cifras y nombres inventados; el mes de agosto de 2026 va del 28 de
 * julio al 27 de agosto, y los saldos se anotaron el 1 de agosto.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("La cuenta de cada movimiento")
class CuentaDeCadaMovimientoTest {

    private static final String PASSWORD = "unaClaveSegura123";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private RefreshTokenRepository refrescos;
    @Autowired private MesPresupuestalRepository meses;
    @Autowired private CompraRepository compras;
    @Autowired private CuentaRepository cuentas;
    @Autowired private TrasladoRepository traslados;
    @Autowired private MovimientoDetectadoRepository detectados;
    @Autowired private ReglaDeteccionRepository reglas;

    private String token;
    private String agosto;
    private String banco;
    private String efectivo;
    private String billetera;

    @BeforeEach
    void preparar() throws Exception {
        detectados.deleteAll();
        reglas.deleteAll();
        traslados.deleteAll();
        compras.deleteAll();
        cuentas.deleteAll();
        refrescos.deleteAll();
        meses.deleteAll();
        usuarios.deleteAll();
        token = registrar();
        agosto = id(enviar(post("/api/meses"),
                "{\"anio\":2026,\"mes\":8,\"ingresoBase\":0,\"copiarPlantillas\":false}"));
        banco = cuenta("Bancolombia", "BANCO", 500000);
        efectivo = cuenta("Efectivo", "EFECTIVO", 20000);
        billetera = cuenta("Nequi", "BILLETERA", 0);
    }

    @Nested
    @DisplayName("Al apuntar")
    class AlApuntar {

        @Test
        void un_ingreso_en_efectivo_sube_el_efectivo_y_no_el_banco() throws Exception {
            enviar(post("/api/meses/" + agosto + "/ingresos"), """
                    {"concepto":"Venta","monto":50000,"fecha":"2026-08-10","recibido":true,
                     "cuentaId":"%s"}
                    """.formatted(efectivo));
            assertThat(saldo(efectivo)).isEqualByComparingTo("70000");
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
            assertThat(movimiento("Venta").get("detalle").asText()).isEqualTo("Efectivo");
        }

        @Test
        void sin_cuenta_el_ingreso_sigue_yendo_al_banco_principal() throws Exception {
            enviar(post("/api/meses/" + agosto + "/ingresos"), """
                    {"concepto":"Venta","monto":50000,"fecha":"2026-08-10","recibido":true}
                    """);
            assertThat(saldo(banco)).isEqualByComparingTo("550000");
            assertThat(saldo(efectivo)).isEqualByComparingTo("20000");
        }

        @Test
        void una_compra_desde_la_billetera_baja_la_billetera_como_debito() throws Exception {
            enviar(post("/api/meses/" + agosto + "/ingresos"), """
                    {"concepto":"Recarga","monto":30000,"fecha":"2026-08-10","recibido":true,
                     "cuentaId":"%s"}
                    """.formatted(billetera));
            JsonNode compra = json.readTree(enviar(post("/api/meses/" + agosto + "/compras"), """
                    {"descripcion":"Almuerzo","monto":12000,"categoria":"ALIMENTACION",
                     "fecha":"2026-08-11","medio":"EFECTIVO","cuentaId":"%s"}
                    """.formatted(billetera)).getResponse().getContentAsString());
            assertThat(compra.get("medio").asText()).isEqualTo("DEBITO");
            assertThat(compra.get("cuentaId").asText()).isEqualTo(billetera);
            assertThat(saldo(billetera)).isEqualByComparingTo("18000");
            assertThat(saldo(efectivo)).isEqualByComparingTo("20000");
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
        }

        @Test
        void un_gasto_pagado_desde_el_efectivo_baja_el_efectivo() throws Exception {
            String gasto = gasto("Peluquería", 15000);
            enviar(post("/api/gastos/" + gasto + "/pagar"),
                    "{\"fecha\":\"2026-08-12\",\"cuentaId\":\"" + efectivo + "\"}");
            assertThat(saldo(efectivo)).isEqualByComparingTo("5000");
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
        }

        @Test
        void una_cuenta_de_otro_usuario_no_se_acepta() throws Exception {
            mvc.perform(auth(post("/api/meses/" + agosto + "/ingresos"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"concepto\":\"x\",\"monto\":1,\"recibido\":true,"
                                    + "\"cuentaId\":\"" + UUID.randomUUID() + "\"}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("Traslados")
    class Traslados {

        @Test
        void sacar_del_cajero_mueve_la_plata_sin_cambiar_el_disponible() throws Exception {
            BigDecimal disponible = disponible();
            enviar(post("/api/traslados"), """
                    {"origenId":"%s","destinoId":"%s","monto":100000,"fecha":"2026-08-13"}
                    """.formatted(banco, efectivo));
            assertThat(saldo(banco)).isEqualByComparingTo("400000");
            assertThat(saldo(efectivo)).isEqualByComparingTo("120000");
            assertThat(disponible()).isEqualByComparingTo(disponible);

            JsonNode m = movimiento("Sacaste efectivo");
            assertThat(m.get("tipo").asText()).isEqualTo("TRASLADO");
            assertThat(m.get("cuenta").asBoolean()).isFalse();
            assertThat(m.get("detalle").asText()).isEqualTo("Bancolombia → Efectivo");

            enviar(delete("/api/traslados/" + m.get("id").asText()), "");
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
            assertThat(saldo(efectivo)).isEqualByComparingTo("20000");
        }

        @Test
        void consignar_y_pasar_a_la_billetera_tienen_su_nombre() throws Exception {
            enviar(post("/api/traslados"), """
                    {"origenId":"%s","destinoId":"%s","monto":10000,"fecha":"2026-08-13"}
                    """.formatted(efectivo, banco));
            enviar(post("/api/traslados"), """
                    {"origenId":"%s","destinoId":"%s","monto":5000,"fecha":"2026-08-14"}
                    """.formatted(banco, billetera));
            assertThat(movimiento("Consignaste efectivo").get("monto").decimalValue())
                    .isEqualByComparingTo("10000");
            assertThat(movimiento("A Nequi").get("detalle").asText())
                    .isEqualTo("Bancolombia → Nequi");
            assertThat(saldo(banco)).isEqualByComparingTo("505000");
        }

        @Test
        void el_reenvio_de_un_traslado_sin_conexion_no_lo_duplica() throws Exception {
            String cuerpo = """
                    {"id":"%s","origenId":"%s","destinoId":"%s","monto":1000,
                     "fecha":"2026-08-13"}
                    """.formatted(UUID.randomUUID(), banco, efectivo);
            enviar(post("/api/traslados"), cuerpo);
            enviar(post("/api/traslados"), cuerpo);
            assertThat(saldo(efectivo)).isEqualByComparingTo("21000");
        }

        @Test
        void a_la_misma_cuenta_no_se_puede() throws Exception {
            mvc.perform(auth(post("/api/traslados")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"origenId\":\"" + banco + "\",\"destinoId\":\"" + banco
                                    + "\",\"monto\":1000}"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void lo_trasladado_antes_de_anotar_el_saldo_no_lo_mueve() throws Exception {
            enviar(post("/api/traslados"), """
                    {"origenId":"%s","destinoId":"%s","monto":1000,"fecha":"2026-07-30"}
                    """.formatted(banco, efectivo));
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
        }
    }

    @Nested
    @DisplayName("En la bandeja")
    class EnLaBandeja {

        @Test
        void lo_que_sale_por_lo_que_falta_de_un_gasto_se_propone_como_su_pago() throws Exception {
            String gasto = gasto("Plan de streaming", 27000);
            JsonNode d = aviso("Bancolombia: LAURA, transferiste $27,000.00 a la llave "
                    + "3000000001 desde tu cuenta *1111 a PERSONA DE PRUEBA el 20/08/26 a las "
                    + "09:00.");
            assertThat(d.get("sugerenciaDestino").asText()).isEqualTo("PAGO");
            assertThat(d.get("sugerenciaObjetivo").asText()).isEqualTo(gasto);
            assertThat(d.get("sugerenciaNombre").asText()).isEqualTo("Plan de streaming");

            JsonNode candidatos = json.readTree(mvc.perform(auth(get(
                            "/api/detectados/" + d.get("id").asText() + "/por-pagar")))
                    .andReturn().getResponse().getContentAsString());
            assertThat(candidatos.get(0).get("id").asText()).isEqualTo(gasto);

            aceptar(d, "{\"destino\":\"PAGO\"}");
            JsonNode pagado = movimiento("Plan de streaming");
            assertThat(pagado.get("monto").decimalValue()).isEqualByComparingTo("-27000");
            assertThat(pagado.get("detalle").asText()).isEqualTo("Bancolombia");
            assertThat(saldo(banco)).isEqualByComparingTo("473000");
        }

        @Test
        void si_se_pago_mas_el_gasto_sube_y_si_menos_queda_un_abono() throws Exception {
            String arriendo = gasto("Arriendo", 100000);
            String luz = gasto("Luz", 40000);
            JsonNode mas = aviso("Bancolombia: Pagaste $105,000.00 a INMOBILIARIA desde tu "
                    + "producto *1111 el 05/08/2026 11:03:27.");
            aceptar(mas, "{\"destino\":\"PAGO\",\"gastoId\":\"" + arriendo + "\"}");
            JsonNode menos = aviso("Bancolombia: Pagaste $10,000.00 a ENERGIA desde tu "
                    + "producto *1111 el 06/08/2026 11:03:27.");
            aceptar(menos, "{\"destino\":\"PAGO\",\"gastoId\":\"" + luz + "\"}");

            JsonNode m = json.readTree(mvc.perform(auth(get(
                    "/api/meses/" + agosto + "/movimientos"))).andReturn().getResponse()
                    .getContentAsString());
            assertThat(m.get("porPagar")).hasSize(1);
            assertThat(m.get("porPagar").get(0).get("pendiente").decimalValue())
                    .isEqualByComparingTo("30000");
            assertThat(movimiento("Arriendo").get("monto").decimalValue())
                    .isEqualByComparingTo("-105000");
        }

        @Test
        void al_abrir_la_bandeja_lo_pendiente_ve_los_gastos_nuevos() throws Exception {
            JsonNode d = aviso("Bancolombia: LAURA, transferiste $27,000.00 a la llave "
                    + "3000000001 desde tu cuenta *1111 a PERSONA DE PRUEBA el 20/08/26 a las "
                    + "09:00.");
            assertThat(d.get("sugerenciaDestino").asText()).isEqualTo("GASTO");
            String gasto = gasto("Plan de streaming", 27000);

            JsonNode bandeja = json.readTree(mvc.perform(auth(get("/api/detectados")))
                    .andReturn().getResponse().getContentAsString());
            assertThat(bandeja.get(0).get("sugerenciaDestino").asText()).isEqualTo("PAGO");
            assertThat(bandeja.get(0).get("sugerenciaObjetivo").asText()).isEqualTo(gasto);
        }

        @Test
        void pagar_una_deuda_por_mas_de_su_saldo_la_salda() throws Exception {
            String deuda = id(enviar(post("/api/deudas"), """
                    {"acreedor":"Préstamo rápido","tipo":"PRESTAMO_BANCARIO",
                     "montoOriginal":180000,"fechaInicio":"2026-08-01"}
                    """));
            JsonNode d = aviso("Bancolombia: Pagaste $200,000.00 a PRESTAMOS SAS desde tu "
                    + "producto *1111 el 10/08/2026 11:03:27.");
            aceptar(d, "{\"destino\":\"ABONO\",\"deudaId\":\"" + deuda + "\"}");

            JsonNode lista = json.readTree(mvc.perform(auth(get("/api/deudas")))
                    .andReturn().getResponse().getContentAsString());
            JsonNode prestamo = null;
            for (JsonNode x : lista) {
                if (x.get("id").asText().equals(deuda)) {
                    prestamo = x;
                }
            }
            assertThat(prestamo).isNotNull();
            assertThat(prestamo.get("saldo").decimalValue()).isEqualByComparingTo("0");
            assertThat(prestamo.get("montoOriginal").decimalValue())
                    .isEqualByComparingTo("200000");
            assertThat(saldo(banco)).isEqualByComparingTo("300000");
        }

        @Test
        void un_retiro_se_propone_como_traslado_al_efectivo() throws Exception {
            JsonNode d = aviso("Bancolombia: Retiraste $100.000,00 en CAJERO_CENTRO de tu "
                    + "T.Deb **4321 el 13/08/2026 a las 10:00. Si tienes dudas, llamanos.");
            assertThat(d.get("estado").asText()).isEqualTo("PENDIENTE");
            assertThat(d.get("sugerenciaDestino").asText()).isEqualTo("TRASLADO");
            assertThat(d.get("sugerenciaObjetivo").asText()).isEqualTo(efectivo);
            assertThat(d.get("cuentaNombre").asText()).isEqualTo("Bancolombia");

            aceptar(d, "{\"destino\":\"TRASLADO\"}");
            assertThat(saldo(banco)).isEqualByComparingTo("400000");
            assertThat(saldo(efectivo)).isEqualByComparingTo("120000");
        }

        @Test
        void una_consignacion_en_corresponsal_sale_del_efectivo() throws Exception {
            JsonNode d = aviso("Bancolombia: Recibiste una consignacion por $15,000 desde el "
                    + "corresponsal TIENDA DEL BARRIO en CIUDAD, el 06/08/26 17:20.");
            assertThat(d.get("sugerenciaDestino").asText()).isEqualTo("TRASLADO");
            aceptar(d, "{\"destino\":\"TRASLADO\"}");
            assertThat(saldo(efectivo)).isEqualByComparingTo("5000");
            assertThat(saldo(banco)).isEqualByComparingTo("515000");
        }

        @Test
        void un_traslado_ya_apuntado_se_reconoce() throws Exception {
            enviar(post("/api/traslados"), """
                    {"origenId":"%s","destinoId":"%s","monto":100000,"fecha":"2026-08-13"}
                    """.formatted(banco, efectivo));
            JsonNode d = aviso("Bancolombia: Retiraste $100.000,00 en CAJERO_CENTRO de tu "
                    + "T.Deb **4321 el 13/08/2026 a las 10:00. Si tienes dudas, llamanos.");
            assertThat(d.get("estado").asText()).isEqualTo("YA_REGISTRADO");
        }

        @Test
        void a_la_billetera_y_siempre_asi() throws Exception {
            String sms = "Bancolombia: LAURA, transferiste $20,000.00 a la llave 3000000002 "
                    + "desde tu cuenta *1111 a LAURA PRUEBA el 15/08/26 a las 09:00.";
            JsonNode d = aviso(sms);
            aceptar(d, "{\"destino\":\"TRASLADO\",\"cuentaId\":\"" + billetera
                    + "\",\"siempre\":true}");
            assertThat(saldo(billetera)).isEqualByComparingTo("20000");

            JsonNode siguiente = aviso(sms.replace("15/08/26", "16/08/26"));
            assertThat(siguiente.get("sugerenciaDestino").asText()).isEqualTo("TRASLADO");
            assertThat(siguiente.get("sugerenciaObjetivo").asText()).isEqualTo(billetera);
        }

        @Test
        void la_regla_de_un_pago_busca_el_gasto_de_ese_mes_por_su_nombre() throws Exception {
            String agostoGasto = gasto("Plan de streaming", 27000);
            String sms = "Bancolombia: LAURA, transferiste $27,000.00 a la llave 3000000001 "
                    + "desde tu cuenta *1111 a PERSONA DE PRUEBA el 20/08/26 a las 09:00.";
            aceptar(aviso(sms), "{\"destino\":\"PAGO\",\"gastoId\":\"" + agostoGasto
                    + "\",\"siempre\":true}");

            String septiembre = id(enviar(post("/api/meses"),
                    "{\"anio\":2026,\"mes\":9,\"ingresoBase\":0,\"copiarPlantillas\":false}"));
            String septiembreGasto = id(enviar(post("/api/meses/" + septiembre + "/gastos"),
                    "{\"nombre\":\"Plan de streaming\",\"categoria\":\"SUSCRIPCIONES\","
                            + "\"monto\":32000}"));
            JsonNode siguiente = aviso(sms.replace("20/08/26", "20/09/26"));
            assertThat(siguiente.get("sugerenciaDestino").asText()).isEqualTo("PAGO");
            assertThat(siguiente.get("sugerenciaObjetivo").asText()).isEqualTo(septiembreGasto);
        }
    }

    // --- ayudantes ---

    @Nested
    @DisplayName("Cuotas de crédito y abonos a deudas")
    class CuotasYAbonos {

        private String credito() throws Exception {
            return id(enviar(post("/api/creditos"), """
                    {"entidad":"Banco Dos","montoOriginal":200000,"tasaEa":30.0,"plazoCuotas":2,
                     "cuotas":[
                       {"numero":1,"fecha":"2026-08-16","saldoCapital":200000,"capital":100000,
                        "interes":4000,"valorCuota":104000},
                       {"numero":2,"fecha":"2026-09-16","saldoCapital":100000,"capital":100000,
                        "interes":2000,"valorCuota":102000}]}
                    """));
        }

        private String primeraCuota(String creditoId) throws Exception {
            return json.readTree(mvc.perform(auth(get("/api/creditos/" + creditoId + "/cuotas")))
                    .andReturn().getResponse().getContentAsString()).get(0).get("id").asText();
        }

        private JsonNode porPagar() throws Exception {
            return json.readTree(mvc.perform(auth(get("/api/meses/" + agosto + "/movimientos")))
                    .andReturn().getResponse().getContentAsString()).get("porPagar");
        }

        @Test
        void la_cuota_del_mes_esta_por_pagar_y_se_paga_desde_otra_cuenta() throws Exception {
            String otroBanco = cuenta("Banco Dos", "BANCO", 1000);
            String cuota = primeraCuota(credito());

            JsonNode pendientes = porPagar();
            assertThat(pendientes).hasSize(1);
            assertThat(pendientes.get(0).get("tipo").asText()).isEqualTo("CUOTA");
            assertThat(pendientes.get(0).get("id").asText()).isEqualTo(cuota);
            assertThat(pendientes.get(0).get("vence").asText()).isEqualTo("2026-08-16");

            enviar(post("/api/traslados"), """
                    {"origenId":"%s","destinoId":"%s","monto":103000,"fecha":"2026-08-15"}
                    """.formatted(banco, otroBanco));
            JsonNode pagada = json.readTree(enviar(put("/api/creditos/cuotas/" + cuota), """
                    {"pagada":true,"fecha":"2026-08-15","cuentaId":"%s"}
                    """.formatted(otroBanco)).getResponse().getContentAsString());
            assertThat(pagada.get("cuentaId").asText()).isEqualTo(otroBanco);

            assertThat(saldo(otroBanco)).isEqualByComparingTo("0");
            assertThat(saldo(banco)).isEqualByComparingTo("397000");
            assertThat(porPagar()).isEmpty();
            assertThat(movimiento("Cuota 1 · Banco Dos").get("detalle").asText())
                    .endsWith("· Banco Dos");
        }

        @Test
        void sin_cuenta_la_cuota_sale_del_principal_y_al_desmarcarla_vuelve() throws Exception {
            String cuota = primeraCuota(credito());
            enviar(put("/api/creditos/cuotas/" + cuota), """
                    {"pagada":true,"fecha":"2026-08-16","cuentaId":"%s"}
                    """.formatted(efectivo));
            assertThat(saldo(efectivo)).isEqualByComparingTo("-84000");

            enviar(put("/api/creditos/cuotas/" + cuota), "{\"pagada\":false}");
            assertThat(saldo(efectivo)).isEqualByComparingTo("20000");

            enviar(put("/api/creditos/cuotas/" + cuota),
                    "{\"pagada\":true,\"fecha\":\"2026-08-16\"}");
            assertThat(saldo(banco)).isEqualByComparingTo("396000");
            assertThat(saldo(efectivo)).isEqualByComparingTo("20000");
        }

        @Test
        void un_abono_desde_la_billetera_baja_la_billetera() throws Exception {
            String deuda = id(enviar(post("/api/deudas"), """
                    {"acreedor":"Tarjeta de la billetera","tipo":"TARJETA_CREDITO",
                     "montoOriginal":90000,"fechaInicio":"2026-08-01"}
                    """));
            JsonNode abono = json.readTree(enviar(post("/api/deudas/" + deuda + "/abonos"), """
                    {"monto":30000,"fecha":"2026-08-12","mesId":"%s","cuentaId":"%s"}
                    """.formatted(agosto, billetera)).getResponse().getContentAsString());
            assertThat(abono.get("cuentaId").asText()).isEqualTo(billetera);
            assertThat(saldo(billetera)).isEqualByComparingTo("-30000");
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
            assertThat(movimiento("Pago a Tarjeta de la billetera").get("detalle").asText())
                    .isEqualTo("Nequi");
        }

        @Test
        void un_cobro_entra_a_la_cuenta_elegida() throws Exception {
            String deuda = id(enviar(post("/api/deudas"), """
                    {"acreedor":"Primo","tipo":"FAMILIAR","aFavor":true,
                     "montoOriginal":40000,"fechaInicio":"2026-08-01"}
                    """));
            enviar(post("/api/deudas/" + deuda + "/abonos"), """
                    {"monto":40000,"fecha":"2026-08-12","mesId":"%s","cuentaId":"%s"}
                    """.formatted(agosto, efectivo));
            assertThat(saldo(efectivo)).isEqualByComparingTo("60000");
            assertThat(saldo(banco)).isEqualByComparingTo("500000");
        }
    }

    private JsonNode aviso(String texto) throws Exception {
        MvcResult r = enviar(post("/api/detectados/avisos"),
                json.writeValueAsString(Map.of("origen", "SMS", "texto", texto)));
        return json.readTree(r.getResponse().getContentAsString()).get("detectado");
    }

    private void aceptar(JsonNode d, String cuerpo) throws Exception {
        enviar(post("/api/detectados/" + d.get("id").asText() + "/aceptar"), cuerpo);
    }

    private String gasto(String nombre, int monto) throws Exception {
        return id(enviar(post("/api/meses/" + agosto + "/gastos"),
                "{\"nombre\":\"" + nombre + "\",\"categoria\":\"OTRO\",\"monto\":" + monto
                        + "}"));
    }

    private String cuenta(String nombre, String tipo, int saldo) throws Exception {
        return id(enviar(post("/api/cuentas"), "{\"nombre\":\"" + nombre + "\",\"tipo\":\""
                + tipo + "\",\"saldo\":" + saldo + ",\"saldoAl\":\"2026-08-01\"}"));
    }

    private BigDecimal saldo(String cuentaId) throws Exception {
        JsonNode lista = json.readTree(mvc.perform(auth(get("/api/cuentas"))).andReturn()
                .getResponse().getContentAsString());
        for (JsonNode c : lista) {
            if (c.get("id").asText().equals(cuentaId)) {
                return c.get("saldo").decimalValue();
            }
        }
        throw new AssertionError("No está la cuenta");
    }

    private BigDecimal disponible() throws Exception {
        return json.readTree(mvc.perform(auth(get("/api/meses/" + agosto + "/resumen")))
                .andReturn().getResponse().getContentAsString()).get("disponibleHoy")
                .decimalValue();
    }

    private JsonNode movimiento(String titulo) throws Exception {
        JsonNode m = json.readTree(mvc.perform(auth(get("/api/meses/" + agosto + "/movimientos")))
                .andReturn().getResponse().getContentAsString());
        for (JsonNode x : m.get("movimientos")) {
            if (x.get("titulo").asText().equals(titulo)) {
                return x;
            }
        }
        throw new AssertionError("No está: " + titulo + " en " + m.get("movimientos"));
    }

    private String id(MvcResult resultado) throws Exception {
        return json.readTree(resultado.getResponse().getContentAsString()).get("id").asText();
    }

    private MvcResult enviar(MockHttpServletRequestBuilder peticion, String cuerpo)
            throws Exception {
        MvcResult resultado = mvc.perform(auth(peticion)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo))
                .andReturn();
        assertThat(resultado.getResponse().getStatus())
                .as(resultado.getResponse().getContentAsString())
                .isBetween(200, 299);
        return resultado;
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder peticion) {
        return peticion.header("Authorization", "Bearer " + token);
    }

    private String registrar() throws Exception {
        String respuesta = mvc.perform(post("/api/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"laura@ejemplo.co\",\"password\":\"" + PASSWORD
                                + "\",\"nombre\":\"Prueba\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(respuesta).get("accessToken").asText();
    }
}
