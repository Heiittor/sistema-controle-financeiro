# Validação

## O que a CI executa

O GitHub Actions executa dois jobs em Ubuntu a cada push para `front`, `back` ou `main` e em pull requests destinados à `main`. [Workflow da CI](../../.github/workflows/ci.yml)

| Área | Verificações |
| --- | --- |
| Backend | Com JDK 24, `./mvnw -B test` compila o projeto e executa os testes de domínio e integração. Os testes de integração usam PostgreSQL isolado com Testcontainers. |
| Frontend | Com Node.js 24, `npm ci` instala as dependências pelo lockfile. Em seguida, a CI executa o lint de TypeScript e templates, os testes com `npm test -- --no-watch` e o build de produção com `npm run build`. |

## Resultados registrados

**Integração com a API em 07/11/2026.** Em um ambiente Docker Compose separado, com PostgreSQL temporário, o roteiro no navegador cobriu cadastro, login, criação de contas e categorias, receitas, despesas e paginação. Uma transferência apareceu no histórico com os saldos atualizados. A criação e a edição de orçamentos foram exercitadas, e um estorno atualizou o saldo e o consumo da categoria. O roteiro também verificou sessão expirada, acesso sem token (401), tentativa de consultar conta alheia (404) e limite de tentativas de login (429).

**Acessibilidade em 07/11/2026.** A avaliação com Chrome e axe-core abrangeu 34 cenários iniciais. Após correções de semântica e contraste, o reteste de 11 cenários do dashboard e de movimentações terminou sem violações detectadas nem erros de JavaScript. A navegação por teclado cobriu o atalho para o conteúdo, o seletor de banco, a legenda do gráfico, os diálogos, o menu móvel e a tabela do dashboard. Nas larguras de 320, 360, 900 e 1440 px, a página permaneceu sem rolagem horizontal.

**Fechamento em 25/11/2026.** Passaram 240 testes de frontend em 40 arquivos e 148 testes de backend, sem falhas ou testes de backend ignorados. O lint e o build de produção passaram dentro dos limites de CSS configurados. Na instalação verificada nessa data, a auditoria do npm reportou zero vulnerabilidades. O commit consolidado `514c654` também passou na [CI da main](https://github.com/Heiittor/sistema-controle-financeiro/actions/runs/45693141662).

## Pendências

- **Revisão visual final.** Conferir as telas em desktop e celular e ajustar o que surgir. A revisão humana com leitor de tela e a conferência de contraste sobre gradientes e imagens complementam os testes automáticos.
- **Publicação.** Definir a hospedagem, substituir a URL local da API no build de produção do frontend e configurar no CORS da API a origem pública da interface. [Configuração do frontend](../src/environments/environment.ts) · [Configuração do Compose](../../docker-compose.yml)
