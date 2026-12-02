package com.controlefinanceiro.api.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class PedidoTransferenciaRepository {
    private final JdbcTemplate jdbc;

    public PedidoTransferenciaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // A restrição única faz um segundo INSERT aguardar o commit ou rollback do primeiro.
    public boolean reservar(Long usuarioId, UUID chave, String descricao) {
        return jdbc.update("""
                INSERT INTO pedidos_transferencia (usuario_id, chave, descricao_enviada)
                VALUES (?, ?, ?) ON CONFLICT (usuario_id, chave) DO NOTHING
                """, usuarioId, chave, descricao) == 1;
    }

    public record Pedido(String descricao, long saidaId, long entradaId) {}

    public Pedido obter(Long usuarioId, UUID chave) {
        return jdbc.queryForObject("""
                SELECT descricao_enviada, saida_id, entrada_id FROM pedidos_transferencia
                WHERE usuario_id = ? AND chave = ?
                """, (rs, linha) -> new Pedido(rs.getString(1), rs.getLong(2), rs.getLong(3)), usuarioId, chave);
    }

    public void concluir(Long usuarioId, UUID chave, Long saidaId, Long entradaId) {
        jdbc.update("""
                UPDATE pedidos_transferencia SET saida_id = ?, entrada_id = ?
                WHERE usuario_id = ? AND chave = ?
                """, saidaId, entradaId, usuarioId, chave);
    }
}
