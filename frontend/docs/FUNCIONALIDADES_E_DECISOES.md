# Funcionalidades e decisões

## Dashboard

Ao selecionar um mês, o usuário acompanha receitas, despesas, resultado do período e despesas por categoria. O painel também apresenta a evolução de receitas e despesas nos seis meses até o mês escolhido, as últimas movimentações e atalhos para lançar receitas e despesas, transferir e consultar orçamentos.

O saldo total soma os saldos atuais de todas as contas do usuário, mesmo quando ele consulta um mês anterior. Já o resultado do mês é a diferença entre receitas e despesas elegíveis. A API agrega os dados no banco e calcula o resultado com `BigDecimal`. Transferências entre contas ficam fora dos totais para evitar dupla contagem. Estornos e lançamentos estornados também ficam fora, inclusive quando o estorno ocorre em um mês posterior. O Angular apresenta os valores calculados pela API. [Serviço do dashboard](../../backend/api/src/main/java/com/controlefinanceiro/api/application/DashboardService.java) · [Testes de consolidação e períodos](../../backend/api/src/test/java/com/controlefinanceiro/api/presentation/DashboardTest.java)

## Histórico de transferências

O usuário transfere entre contas próprias e consulta data, descrição, valor, origem e destino de cada operação. Pode percorrer o histórico por páginas ou filtrar uma conta para ver tanto as entradas quanto as saídas.

Uma transferência gera dois lançamentos com o mesmo identificador, um débito na origem e um crédito no destino. A consulta une o par por esse identificador, verifica o dono das duas contas e pagina o resultado. Assim cada operação ocupa uma linha, e o total da paginação conta transferências. [Consulta do histórico](../../backend/api/src/main/java/com/controlefinanceiro/api/infrastructure/TransacaoRepository.java) · [Testes de direção, paginação e isolamento](../../backend/api/src/test/java/com/controlefinanceiro/api/presentation/TransferenciaApiTest.java)

## Orçamentos mensais

O usuário define um limite por categoria de despesa e mês. Depois, pode editar o limite e acompanhar o gasto da categoria em todas as suas contas, o valor restante e o percentual consumido. O resumo considera o mês inteiro, inclusive quando a lista ocupa várias páginas. O alerta de atenção vai de 80% a 100%, inclusive. O excesso começa quando o gasto supera o limite. [Cálculo do consumo](../../backend/api/src/main/java/com/controlefinanceiro/api/domain/ConsumoOrcamento.java)

O PostgreSQL exige que a combinação de usuário, categoria e mês seja única. Isso protege o planejamento contra duplicatas mesmo quando dois pedidos chegam ao mesmo tempo. O teste de integração envia duas criações idênticas em paralelo, verifica uma criação (201) e um conflito (409) e confirma que o mês contém um único orçamento. [Restrição de unicidade](../../backend/api/src/main/resources/db/migration/V8__orcamentos.sql) · [Testes de orçamentos](../../backend/api/src/test/java/com/controlefinanceiro/api/presentation/OrcamentoApiTest.java)

As decisões gerais de arquitetura estão em [DECISOES.md](../../DECISOES.md). Os contratos HTTP podem ser consultados com a API local em execução no [Swagger](http://localhost:8080/swagger-ui/index.html).
