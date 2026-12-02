CREATE TABLE pedidos_transferencia (
    usuario_id BIGINT NOT NULL REFERENCES usuarios(id),
    chave UUID NOT NULL,
    descricao_enviada VARCHAR(255) NOT NULL,
    saida_id BIGINT REFERENCES transacoes(id),
    entrada_id BIGINT REFERENCES transacoes(id),
    PRIMARY KEY (usuario_id, chave),
    CHECK ((saida_id IS NULL) = (entrada_id IS NULL))
);
