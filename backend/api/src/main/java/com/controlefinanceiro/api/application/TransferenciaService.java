package com.controlefinanceiro.api.application;

import com.controlefinanceiro.api.domain.AcaoAuditoria;
import com.controlefinanceiro.api.domain.Conta;
import com.controlefinanceiro.api.domain.Conta.ParTransferencia;
import com.controlefinanceiro.api.domain.Dinheiro;
import com.controlefinanceiro.api.domain.EntidadeAuditada;
import com.controlefinanceiro.api.domain.exception.RecursoNaoEncontradoException;
import com.controlefinanceiro.api.domain.exception.RegraDeNegocioException;
import com.controlefinanceiro.api.infrastructure.ContaRepository;
import com.controlefinanceiro.api.infrastructure.PedidoTransferenciaRepository;
import com.controlefinanceiro.api.domain.exception.ConflitoException;
import com.controlefinanceiro.api.infrastructure.TransacaoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Service
public class TransferenciaService {

    private final ContaRepository contaRepository;
    private final TransacaoRepository transacaoRepository;
    private final AuditoriaService auditoriaService;
    private final PedidoTransferenciaRepository pedidos;

    public TransferenciaService(ContaRepository contaRepository,
                                TransacaoRepository transacaoRepository,
                                AuditoriaService auditoriaService, PedidoTransferenciaRepository pedidos) {
        this.pedidos = pedidos;
        this.contaRepository = contaRepository;
        this.transacaoRepository = transacaoRepository;
        this.auditoriaService = auditoriaService;
    }

    // IMPORTANTE: tudo ou nada. Falhou em qualquer ponto, nada é gravado.
    @Transactional
    public ParTransferencia transferir(Long usuarioId, Long contaOrigemId, Long contaDestinoId,
                                       String descricao, Dinheiro valor, LocalDate data, UUID chave) {
        if (chave != null && !pedidos.reservar(usuarioId, chave, descricao)) {
            var pedido = pedidos.obter(usuarioId, chave);
            var saida = transacaoRepository.findByIdAndContaUsuarioId(pedido.saidaId(), usuarioId).orElseThrow();
            var entrada = transacaoRepository.findByIdAndContaUsuarioId(pedido.entradaId(), usuarioId).orElseThrow();
            if (!saida.getConta().getId().equals(contaOrigemId) || !entrada.getConta().getId().equals(contaDestinoId)
                    || !pedido.descricao().equals(descricao) || !saida.getValor().equals(valor)
                    || !saida.getData().equals(data)) {
                throw new ConflitoException("A chave de idempotência já foi usada com outros dados.");
            }
            return new ParTransferencia(saida, entrada);
        }
        if (Objects.equals(contaOrigemId, contaDestinoId)) {
            throw new RegraDeNegocioException("A conta de origem e a de destino devem ser diferentes.");
        }

        // Carrega sempre na mesma ordem (menor id primeiro), independente de quem é origem.
        Conta origem;
        Conta destino;
        if (contaOrigemId < contaDestinoId) {
            origem = buscarConta(usuarioId, contaOrigemId);
            destino = buscarConta(usuarioId, contaDestinoId);
        } else {
            destino = buscarConta(usuarioId, contaDestinoId);
            origem = buscarConta(usuarioId, contaOrigemId);
        }

        // As regras (saldo, mesmo dono) moram na Conta. O Service só conduz.
        ParTransferencia par = origem.transferirPara(destino, descricao, valor, data);

        contaRepository.save(origem);
        contaRepository.save(destino);
        transacaoRepository.save(par.saida());
        transacaoRepository.save(par.entrada());

        // Um registro por transferência (no id da saída), com as duas contas e o id que liga o par.
        auditoriaService.registrar(usuarioId, AcaoAuditoria.TRANSFERIR, EntidadeAuditada.TRANSACAO,
                par.saida().getId(),
                "origem=" + contaOrigemId + "; destino=" + contaDestinoId
                        + "; valor=" + valor.valor().toPlainString()
                        + "; transferenciaId=" + par.saida().getTransferenciaId());
        if (chave != null) {
            pedidos.concluir(usuarioId, chave, par.saida().getId(), par.entrada().getId());
        }
        return par;
    }

    // IMPORTANTE: busca com o dono. Conta de outro usuário = "não encontrada" (404).
    private Conta buscarConta(Long usuarioId, Long contaId) {
        return contaRepository.findByIdAndUsuarioId(contaId, usuarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Conta não encontrada."));
    }
}
