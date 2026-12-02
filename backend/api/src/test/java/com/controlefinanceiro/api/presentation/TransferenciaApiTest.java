package com.controlefinanceiro.api.presentation;

import com.controlefinanceiro.api.IntegracaoBase;
import com.controlefinanceiro.api.application.TransferenciaService;
import com.controlefinanceiro.api.domain.Dinheiro;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransferenciaApiTest extends IntegracaoBase {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    private Sessao ana;
    private Sessao beto;
    private long contaA1;
    private long contaA2;
    private long contaDoBeto;

    @BeforeEach
    void prepararCenario() throws Exception {
        ana = cadastrarELogar(mockMvc, "Ana");
        beto = cadastrarELogar(mockMvc, "Beto");

        contaA1 = criar("/contas", ana, "{\"nome\":\"Nubank\"}");
        contaA2 = criar("/contas", ana, "{\"nome\":\"Itaú\"}");
        contaDoBeto = criar("/contas", beto, "{\"nome\":\"Inter\"}");
        long categoria = criar("/categorias", ana, "{\"nome\":\"Salário\",\"tipo\":\"RECEITA\"}");

        mockMvc.perform(post("/contas/{id}/receitas", contaA1)
                        .header("Authorization", bearer(ana))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoriaId\":" + categoria
                                + ",\"descricao\":\"Salario\",\"valor\":100.00,\"data\":\"2026-10-01\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void deveTransferirEntreContasDoMesmoUsuario() throws Exception {
        transferir(ana, contaA1, contaA2, "40.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transferenciaId").isNotEmpty())
                .andExpect(jsonPath("$.contaOrigemId").value(contaA1))
                .andExpect(jsonPath("$.contaDestinoId").value(contaA2));

        conferirSaldo(contaA1, "60.00");
        conferirSaldo(contaA2, "40.00");
        assertEquals(2, contarTransferencias());
    }

    @Test
    void deveAparecerNoHistoricoDasDuasContasSemCategoria() throws Exception {
        transferir(ana, contaA1, contaA2, "40.00").andExpect(status().isCreated());

        mockMvc.perform(get("/contas/{id}/transacoes", contaA1)
                        .header("Authorization", bearer(ana))
                        .param("inicio", "2026-10-01").param("fim", "2026-10-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conteudo[?(@.tipo=='TRANSFERENCIA_SAIDA')].categoriaId").value(
                        org.hamcrest.Matchers.contains((Object) null)));

        mockMvc.perform(get("/contas/{id}/transacoes", contaA2)
                        .header("Authorization", bearer(ana))
                        .param("inicio", "2026-10-01").param("fim", "2026-10-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElementos").value(1))
                .andExpect(jsonPath("$.conteudo[0].tipo").value("TRANSFERENCIA_ENTRADA"));
    }

    @Test
    void deveRecusarSaldoInsuficienteSemAlterarNada() throws Exception {
        transferir(ana, contaA1, contaA2, "100.01")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.mensagem").value("Saldo insuficiente."));

        conferirSaldo(contaA1, "100.00");
        conferirSaldo(contaA2, "0.00");
        assertEquals(0, contarTransferencias());
    }

    @Test
    void deveRecusarMesmaConta() throws Exception {
        transferir(ana, contaA1, contaA1, "10.00")
                .andExpect(status().isUnprocessableEntity());

        conferirSaldo(contaA1, "100.00");
        assertEquals(0, contarTransferencias());
    }

    @Test
    void naoDevePoderTransferirParaContaDeOutroUsuario() throws Exception {
        transferir(ana, contaA1, contaDoBeto, "10.00")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensagem").value("Conta não encontrada."));

        conferirSaldo(contaA1, "100.00");
        conferirSaldo(contaDoBeto, "0.00");
        assertEquals(0, contarTransferencias());
    }

    @Test
    void naoDevePoderTransferirDaContaDeOutroUsuario() throws Exception {
        transferir(beto, contaA1, contaDoBeto, "10.00")
                .andExpect(status().isNotFound());

        conferirSaldo(contaA1, "100.00");
        assertEquals(0, contarTransferencias());
    }

    @Test
    void deveRecusarValorInvalido() throws Exception {
        transferir(ana, contaA1, contaA2, "0").andExpect(status().isBadRequest());
        transferir(ana, contaA1, contaA2, "10.005").andExpect(status().isUnprocessableEntity());

        conferirSaldo(contaA1, "100.00");
        assertEquals(0, contarTransferencias());
    }

    @Test
    void deveExigirToken() throws Exception {
        mockMvc.perform(post("/transferencias")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo(contaA1, contaA2, "10.00")))
                .andExpect(status().isUnauthorized());
    }

    private final UUID chave = UUID.randomUUID();

    private ResultActions enviar(Sessao usuario, UUID id, long origem, long destino, String valor) throws Exception {
        return mockMvc.perform(post("/transferencias").header("Authorization", bearer(usuario))
                .header("Idempotency-Key", id).contentType(MediaType.APPLICATION_JSON)
                .content(corpo(origem, destino, valor)));
    }

    private String confirmar(UUID id) throws Exception {
        return enviar(ana, id, contaA1, contaA2, "40.00").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private void conferirOperacoes(int quantidade) {
        conferirSaldo(contaA1, Integer.toString(100 - 40 * quantidade));
        conferirSaldo(contaA2, Integer.toString(40 * quantidade));
        assertEquals(2 * quantidade, contarTransferencias());
        assertEquals(quantidade, jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE usuario_id = ? AND acao = 'TRANSFERIR'", Integer.class, ana.id()));
    }

    @Test
    void reenvioDevolveRespostaOriginal() throws Exception {
        assertEquals(confirmar(chave), confirmar(chave));
        conferirOperacoes(1);
    }

    @Test
    void retomaPedidoGravadoMesmoSemReceberAPrimeiraResposta() throws Exception {
        // A gravação terminou, mas o cliente não recebeu o corpo nem o ID gerado.
        enviar(ana, chave, contaA1, contaA2, "40.00").andExpect(status().isCreated());
        conferirOperacoes(1);
        confirmar(chave);
        conferirOperacoes(1);
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM transacoes WHERE conta_id = ? AND tipo = 'TRANSFERENCIA_SAIDA'",
                Integer.class, contaA1));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM transacoes WHERE conta_id = ? AND tipo = 'TRANSFERENCIA_ENTRADA'",
                Integer.class, contaA2));
    }

    @Test
    void doisPedidosSimultaneosEfetuamUmaTransferencia() throws Exception {
        var inicio = new CyclicBarrier(2);
        Callable<String> enviarSimultaneamente = () -> {
            inicio.await(10, TimeUnit.SECONDS);
            return confirmar(chave);
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var primeiro = executor.submit(enviarSimultaneamente);
            var segundo = executor.submit(enviarSimultaneamente);
            assertEquals(primeiro.get(15, TimeUnit.SECONDS), segundo.get(15, TimeUnit.SECONDS));
        }
        conferirOperacoes(1);
    }

    @Test
    void mesmaChaveComOutroValorRetornaConflito() throws Exception {
        confirmar(chave);
        enviar(ana, chave, contaA1, contaA2, "10").andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("A chave de idempotência já foi usada com outros dados."));
        conferirOperacoes(1);
    }

    @Test
    void outraChavePermiteNovaTransferenciaIdentica() throws Exception {
        org.junit.jupiter.api.Assertions.assertNotEquals(confirmar(chave), confirmar(UUID.randomUUID()));
        conferirOperacoes(2);
    }

    @Test
    void chavePertenceAoUsuario() throws Exception {
        confirmar(chave);
        enviar(beto, chave, contaA1, contaA2, "40.00").andExpect(status().isNotFound());
        long destino = criar("/contas", beto, "{\"nome\":\"Reserva\"}");
        long categoria = criar("/categorias", beto, "{\"nome\":\"Renda\",\"tipo\":\"RECEITA\"}");
        criar("/contas/" + contaDoBeto + "/receitas", beto,
                "{\"categoriaId\":" + categoria + ",\"descricao\":\"Renda\",\"valor\":50,\"data\":\"2026-10-01\"}");
        enviar(beto, chave, contaDoBeto, destino, "10").andExpect(status().isCreated());
        conferirSaldo(contaDoBeto, "40");
        conferirSaldo(destino, "10");
    }

    @Test
    void rollbackDepoisDaAuditoriaDesfazTodaAOperacao(
            @Autowired TransferenciaService servico, @Autowired TransactionTemplate transacao) throws Exception {
        transacao.executeWithoutResult(status -> {
            servico.transferir(ana.id(), contaA1, contaA2, "Reserva", new Dinheiro(new BigDecimal("40")),
                    LocalDate.of(2026, 10, 5), chave);
            status.setRollbackOnly();
        });
        conferirOperacoes(0);
        confirmar(chave);
        conferirOperacoes(1);
    }

    @Test
    void falhaReverteReservaESaldos() throws Exception {
        enviar(ana, chave, contaA1, contaA2, "101").andExpect(status().isUnprocessableEntity());
        conferirOperacoes(0);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pedidos_transferencia WHERE usuario_id = ?",
                Integer.class, ana.id()));
        confirmar(chave);
        conferirOperacoes(1);
    }

    @Test
    void deveListarUmaLinhaPorOperacaoComDirecaoNomesEPaginacaoEstavel() throws Exception {
        String primeira = transferir(ana, contaA1, contaA2, "30.00")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String segunda = transferir(ana, contaA2, contaA1, "10.00")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String idPrimeira = JsonPath.read(primeira, "$.transferenciaId");
        String idSegunda = JsonPath.read(segunda, "$.transferenciaId");
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElementos").value(2))
                .andExpect(jsonPath("$.totalPaginas").value(2))
                .andExpect(jsonPath("$.conteudo.length()").value(1))
                .andExpect(jsonPath("$.conteudo[0].transferenciaId").value(idSegunda))
                .andExpect(jsonPath("$.conteudo[0].contaOrigemId").value(contaA2))
                .andExpect(jsonPath("$.conteudo[0].contaOrigemNome").value("Itaú"))
                .andExpect(jsonPath("$.conteudo[0].contaDestinoNome").value("Nubank"))
                .andExpect(jsonPath("$.conteudo[0].valor").value(10));
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana))
                        .param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagina").value(1))
                .andExpect(jsonPath("$.conteudo[0].transferenciaId").value(idPrimeira));
        conferirSaldo(contaA1, "80.00");
        conferirSaldo(contaA2, "20.00");
        assertEquals(4, contarTransferencias());
    }

    @Test
    void filtroDeContaIncluiOsDoisSentidosSemDuplicarEIgnoraOutrasContas() throws Exception {
        long terceira = criar("/contas", ana, "{\"nome\":\"Reserva\"}");
        transferir(ana, contaA1, contaA2, "30.00").andExpect(status().isCreated());
        transferir(ana, contaA2, contaA1, "10.00").andExpect(status().isCreated());
        transferir(ana, contaA1, terceira, "10.00").andExpect(status().isCreated());
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana))
                        .param("contaId", String.valueOf(contaA2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElementos").value(2))
                .andExpect(jsonPath("$.conteudo[0].contaOrigemId").value(contaA2))
                .andExpect(jsonPath("$.conteudo[1].contaDestinoId").value(contaA2));
    }

    @Test
    void historicoNaoTemCorteDePeriodoENaoIncluiReceitasDespesasOuEstornos() throws Exception {
        mockMvc.perform(post("/transferencias").header("Authorization", bearer(ana))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo(contaA1, contaA2, "10.00").replace("2026-10-05", "2020-01-01")))
                .andExpect(status().isCreated());
        long categoria = criar("/categorias", ana, "{\"nome\":\"Mercado\",\"tipo\":\"DESPESA\"}");
        long despesa = criar("/contas/" + contaA1 + "/despesas", ana,
                "{\"categoriaId\":" + categoria + ",\"descricao\":\"Compra\",\"valor\":5,\"data\":\"2026-10-01\"}");
        mockMvc.perform(post("/contas/{id}/transacoes/{tid}/estorno", contaA1, despesa)
                        .header("Authorization", bearer(ana))).andExpect(status().isCreated());
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElementos").value(1))
                .andExpect(jsonPath("$.conteudo[0].data").value("2020-01-01"));
    }

    @Test
    void historicoExigeTokenENaoVazaDadosDeOutroUsuario() throws Exception {
        transferir(ana, contaA1, contaA2, "10.00").andExpect(status().isCreated());
        mockMvc.perform(get("/transferencias")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(beto)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElementos").value(0));
        for (long conta : new long[]{contaDoBeto, Long.MAX_VALUE}) {
            mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana))
                            .param("contaId", String.valueOf(conta)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.mensagem").value("Conta não encontrada."));
        }
    }

    @Test
    void consultaRestringeAsDuasPontasAoDonoMesmoComParInconsistente() throws Exception {
        transferir(ana, contaA1, contaA2, "10.00").andExpect(status().isCreated());
        // Defesa adicional: um dado inconsistente no banco não deve abrir acesso cruzado.
        jdbc.update("update transacoes set conta_id = ? where conta_id = ? and tipo = 'TRANSFERENCIA_ENTRADA'",
                contaDoBeto, contaA2);
        for (Sessao sessao : new Sessao[]{ana, beto}) {
            mockMvc.perform(get("/transferencias").header("Authorization", bearer(sessao)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElementos").value(0));
        }
    }

    @Test
    void historicoAplicaLimitesDePaginaEValidaTiposDeParametros() throws Exception {
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana))
                        .param("page", "-1").param("size", "10000"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pagina").value(0))
                .andExpect(jsonPath("$.tamanho").value(100));
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)).param("size", "0"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tamanho").value(20));
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)).param("page", "xyz"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)).param("contaId", "xyz"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)).param("page", "99"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.conteudo").isEmpty());
    }

    @Test
    void historicoExecutaSomenteConsultaDaPaginaEContagemSemNMaisUm() throws Exception {
        transferir(ana, contaA1, contaA2, "10.00").andExpect(status().isCreated());
        transferir(ana, contaA1, contaA2, "10.00").andExpect(status().isCreated());
        var estatisticas = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean habilitado = estatisticas.isStatisticsEnabled();
        estatisticas.setStatisticsEnabled(true);
        try {
            long antes = estatisticas.getQueryExecutionCount();
            mockMvc.perform(get("/transferencias").header("Authorization", bearer(ana)).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElementos").value(2));
            assertEquals(2, estatisticas.getQueryExecutionCount() - antes);
        } finally {
            estatisticas.setStatisticsEnabled(habilitado);
        }
    }

    private ResultActions transferir(Sessao sessao, long origem, long destino, String valor) throws Exception {
        return mockMvc.perform(post("/transferencias")
                .header("Authorization", bearer(sessao))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo(origem, destino, valor)));
    }

    private String corpo(long origem, long destino, String valor) {
        return "{\"contaOrigemId\":" + origem + ",\"contaDestinoId\":" + destino
                + ",\"descricao\":\"Reserva\",\"valor\":" + valor + ",\"data\":\"2026-10-05\"}";
    }

    private void conferirSaldo(long conta, String esperado) {
        BigDecimal saldo = jdbc.queryForObject(
                "SELECT saldo FROM contas WHERE id = ?", BigDecimal.class, conta);
        assertEquals(0, new BigDecimal(esperado).compareTo(saldo));
    }

    // Linhas de transferência nas contas deste cenário (cada transferência gera 2).
    private int contarTransferencias() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM transacoes WHERE transferencia_id IS NOT NULL "
                        + "AND conta_id IN (?, ?, ?)", Integer.class, contaA1, contaA2, contaDoBeto);
    }

    private long criar(String rota, Sessao sessao, String corpo) throws Exception {
        String resposta = mockMvc.perform(post(rota)
                        .header("Authorization", bearer(sessao))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(resposta, "$.id")).longValue();
    }
}
