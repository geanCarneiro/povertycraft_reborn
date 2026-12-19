# PovertyCraft Reborn

## Segurança

- Trate dados recebidos de clientes, servidores e arquivos como não confiáveis. Valide limites, tipos e permissões antes de usá-los.
- Mantenha compras, vendas, inventários e saldos sob autoridade do servidor. Confira a propriedade dos dados e a integridade das transações, inclusive em falhas e reconexões.
- Limite a frequência e o custo de requisições de rede por jogador. Evite trabalho caro e respostas grandes sem controle na thread do servidor.
- Verifique componentes de itens antes de vendê-los, especialmente contêineres com conteúdo. Evite perda de itens e possibilidades de duplicação ou ganho indevido.
- Use aritmética com verificação de estouro para valores monetários. Valide preços, quantidades e dados persistidos antes de usá-los.
- Trate checksums de cache como verificação de integridade, sem presumir autenticidade. Considere arquivos de mundos importados e configurações inválidas.
- Ao alterar esses caminhos, teste entradas inválidas, limites, requisições repetidas e transações interrompidas quando viável. Informe o que não foi validado.
- Durante uma revisão, relate os riscos e suas evidências. Corrija o código somente com autorização explícita.

## Memória do projeto

- Recriação independente do PovertyCraft original para Minecraft Java com Fabric. A versão registrada na transição é 0.1.14, para Minecraft 26.4. Confira `build.gradle` e `fabric.mod.json` antes de assumir versões.
- O criador original pediu crédito como **lukeyshrimp**. Autorizou a continuação e o compartilhamento, com a condição de não associar o mod a apostas, cassinos, roleta, jogos de azar ou loot boxes, inclusive em servidores. Recompensas aleatórias de ações normais do jogo são permitidas.
- O usuário decidiu manter MIT para o código e a documentação próprios e registrar a diretriz sobre apostas no README. Não atribua à MIT direitos sobre materiais de terceiros nem trate a mensagem como transferência formal de titularidade.
- Consulte `README.md`, `docs/documentacao-tecnica.md`, `docs/decisoes-de-economia.md` e `docs/teste-de-integracao.md` para comportamento, decisões e testes.
- Na primeira sessão de transição, leia `../CONTEXTO-CLAUDE.md`, que registra o histórico das duas conversas e os pontos de parada. Consulte-o de novo para recuperar contexto. Confira o estado atual dos arquivos e do Git antes de agir.
- Na transição, a revisão estática de segurança identificou riscos pendentes (ver `../CONTEXTO-CLAUDE.md`). Correções de código ainda precisam de autorização explícita.
- O JAR de integração é separado do de produção. Avise o usuário se a lógica de integração mudar e exigir a substituição do JAR de teste.
- `../minecraft PovertyCraft Original` contém material de terceiros usado só como referência histórica. Não inclua seus JARs ou recursos neste repositório.

## Releases

- Notas de release e textos públicos ficam em inglês primeiro e português depois, no mesmo texto. Atualize os dois idiomas juntos, com o mesmo conteúdo, a cada release ou edição. O README e a documentação seguem em português por ora.

## Instruções gerais

As regras gerais de colaboração ficam em `~/.claude/CLAUDE.md` (global do usuário). Mantenha neste arquivo apenas regras e fatos específicos do mod. Registre novas decisões confirmadas na documentação pertinente e atualize a memória quando necessário. Se a memória automática do Claude estiver habilitada, confira-a com `/memory` e evite duplicar ou contradizer estas instruções.
