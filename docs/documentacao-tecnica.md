# Documentação técnica do PovertyCraft Reborn

Esta referência descreve o comportamento da versão 0.1.14 conforme o código do projeto. O mod usa Fabric para Minecraft 26.4 e Java 25. A configuração efetiva de cada mundo pode variar com datapacks, mods e arquivos de compatibilidade.

## Estrutura

| Local | Responsabilidade |
| --- | --- |
| `src/main/java/povertycraft/PovertyCraft.java` | Inicialização, comandos, transações, previsão de venda e regras de coleta. |
| `src/main/java/povertycraft/MarketPackets.java` | Mensagens entre cliente e servidor. |
| `src/main/java/povertycraft/economy/` | Catálogo, estimativa de recursos, receitas, caches, configuração e carteiras. |
| `src/main/java/povertycraft/mixin/` | Interceptação das grades de fabricação e do Crafter. |
| `src/client/java/povertycraft/client/` | Loja, HUD, painel de venda, ícones e integração com as telas. |
| `src/main/resources/data/povertycraft/` | Regras de preço, famílias, transformações e ordem de variantes. |
| `src/gametest/` | Mod de teste de integração, empacotado separadamente. |

## Ciclo de vida

1. O servidor registra mensagens, eventos e o comando de consulta de preço.
2. Ao iniciar o servidor ou concluir um `/reload` com sucesso, `VanillaCatalog` carrega recursos, receitas e configurações de compatibilidade.
3. `VanillaYield` estima a oferta dos recursos naturais. `RawPriceCache` reutiliza os preços quando a impressão digital das entradas coincide.
4. `PriceCatalog` calcula os valores derivados. `DerivedPriceCache` reutiliza resultados e recalcula dependências afetadas por mudanças.
5. O servidor prepara as ofertas enviadas à loja e mantém a autoridade sobre compras, vendas e saldo.

O catálogo é recalculado no servidor. Alterações nos arquivos de compatibilidade são aplicadas na próxima inicialização ou após um `/reload` bem-sucedido.

## Economia

### Recursos brutos

O estimador usa dados disponíveis nos recursos carregados, incluindo geração de mundo, tabelas de saque e fontes renováveis. Há aproximações determinísticas para oportunidades de coleta, rendimento de criaturas, agricultura e outras fontes. O resultado é uma pontuação de oferta. Quanto maior a oferta estimada, menor tende a ser o preço.

Uma curva limitada converte a pontuação em centavos. As referências atuais são carvão a `$0,62`, diamante a `$200,00` e teto de `$5.000,00` para a curva de recursos brutos. O teto não limita necessariamente preços derivados. Itens sem fonte identificada e sem receita reconhecida podem receber a referência comum de fallback. Itens excluídos pelas regras não são cotados por esse procedimento.

As estimativas não dependem do progresso do jogador. A pontuação é uma aproximação do modelo, sem medição do rendimento real da partida. Famílias de preço equivalentes compartilham uma referência. Grupos visuais da loja podem reunir itens com preços diferentes.

### Receitas e transformações

O catálogo reconhece receitas vanilla de fabricação, corte, fundição e outras formas de cozimento, além de melhorias de ferraria e poções. O cálculo considera quantidades, alternativas de ingredientes, combustível, subprodutos e desgaste de ferramenta quando disponíveis. Receitas customizadas fora dos formatos reconhecidos exigem configuração ou podem ficar sem cotação adequada.

O valor nominal parte dos insumos e aplica os bônus configurados em `recipe_balance.json` conforme o tipo de processamento. O padrão é 5% para processamento e 15% para os itens de utilidade listados. Conversões reversíveis reconhecidas não recebem bônus. O custo por unidade considera a quantidade produzida, o combustível, os subprodutos e o desgaste aplicável. Entre receitas alternativas, o cálculo procura o menor valor válido.

A margem padrão de compra é de 25% sobre o valor nominal, com arredondamento para cima em centavos. Uma cotação explícita pode definir o preço de compra. Picaretas têm metas mínimas de compra relacionadas à durabilidade e à referência do carvão. A picareta de ouro tem uma regra própria.

Uma etapa separada limita a revenda pelo custo de aquisição das rotas conhecidas que podem ser executadas no jogo. A fabricação nas grades está desativada e não conta como rota de aquisição. Para esse limite, o desgaste de ferramentas é ignorado e os subprodutos são creditados. Assim, uma transformação de itens comprados não deve gerar lucro pela rota identificada. A proteção depende das rotas que o catálogo consegue interpretar. O comando abaixo informa a origem da cotação e sinaliza quando a revenda foi limitada.

```text
/povertycraft preco minecraft:diamond
```

### Itens com componentes

- Itens com durabilidade usam 30% do valor de revenda como parcela residual e 70% proporcionais à durabilidade restante. Encantamentos podem acrescentar um prêmio.
- O prêmio de encantamento usa o custo estimado de lápis-lazúli e experiência a partir do nível e do custo mínimo de encantamento. Livros encantados usam o livro comum como base.
- Baldes preenchidos usam ofertas específicas e valores de conteúdo definidos em `recipe_balance.json`.
- Poções são identificadas pelos componentes do item. A composição considera os ingredientes e o custo de combustível da preparação.

## Loja e transações

A interface agrupa ofertas visualmente e permite escolher variantes e quantidade. Os grupos são ordenados pelo nome de exibição, com normalização de acentos e desempate por identificador. As origens vêm dos namespaces dos itens ofertados. As categorias usam as abas criativas disponíveis e podem incluir itens de mais de uma origem. Ícones de mods usam metadados quando disponíveis e têm um ícone padrão como alternativa.

Uma origem aparece quando há ao menos uma oferta com seu namespace. A lista começa por Todas e Minecraft, seguidos das demais origens por nome. Se o namespace não corresponder a um ID de mod do Fabric, a interface usa o próprio namespace como nome. O ícone padrão é um pacote. Categorias de um mod ficam disponíveis ao selecionar Todas ou a origem correspondente. Categorias do Minecraft também podem aparecer para outras origens quando contêm ofertas delas.

O servidor valida a oferta e seus componentes, quantidade, saldo e espaço no inventário antes de comprar. A venda das grades usa os itens reais no servidor. A previsão é atualizada quando o total muda. Itens sem valor de venda permanecem na grade.

Shulker boxes e bundles com itens dentro e bestas carregadas (componentes `CONTAINER`, `BUNDLE_CONTENTS` e `CHARGED_PROJECTILES`) não são vendáveis: `PovertyCraft.salePrice` devolve 0 para eles, o que vale para a grade, a previsão e o Crafter, e o conteúdo nunca é apagado nem cotado. Vazios, eles são vendáveis. Se uma conta de preço estourar `long`, `salePrice` também devolve 0, para que o tick do servidor não falhe. As duas situações registram um aviso no log, uma vez por tipo de item e por execução do servidor. Itens sem cotação não geram aviso.

Cada jogador tem um intervalo mínimo entre pedidos aceitos, contado em ticks do servidor e por tipo: 20 para abrir a loja, 2 para comprar e 5 para vender. Pedidos mais rápidos são descartados sem resposta. Os valores estão em `PovertyCraft` (`OPEN_SHOP_INTERVAL_TICKS`, `BUY_INTERVAL_TICKS`, `SELL_INTERVAL_TICKS`) e o estado é descartado quando o jogador sai.

As carteiras são dados salvos do mundo, indexados pelo UUID do jogador e armazenados em centavos. O saldo inicial é zero. Saldos negativos lidos do disco são redefinidos para zero, com aviso no log. Ao morrer, o jogador perde 0%, 20%, 40% ou 60% do saldo nas dificuldades Pacífico, Fácil, Normal ou Difícil, respectivamente.

O Crafter registra o UUID do jogador que o colocou. A cada 100 ticks, com um deslocamento baseado na posição, vende uma unidade vendável e credita a carteira do proprietário. O bloco precisa estar sendo processado pelo servidor. O acionamento por redstone e a fabricação nesse bloco são desativados.

## Configuração de compatibilidade

O servidor procura arquivos opcionais em `config/povertycraft/compatibility/<nome>/`. Cada pasta pode conter `catalog.json`, `transformations.json` ou ambos. O nome da pasta é livre. Os exemplos usam IDs ilustrativos de um mod que precisa estar instalado.

### Preços

```json
{
  "version": 1,
  "items": {
    "examplemod:tin_ore": { "sell": 12.00 },
    "examplemod:tin_ingot": { "sell": 13.50, "buy": 16.88 }
  }
}
```

`sell` é o valor recebido pelo jogador. `buy` é opcional e deve ser maior que `sell`. Use números positivos com até duas casas decimais. O preço configurado influencia receitas dependentes. Se houver uma rota conhecida de aquisição mais barata, a revenda pode ser limitada. Famílias de preço equivalentes compartilham a cotação.

### Transformações

```json
{
  "version": 1,
  "transformations": {
    "examplemod:hammering": {
      "input": { "item": "examplemod:tin_ingot", "count": 1 },
      "output": { "item": "examplemod:tin_plate", "count": 1 },
      "tool": { "item": "examplemod:hammer", "damage": 1 },
      "byproducts": [{ "item": "examplemod:tin_shavings", "count": 2 }]
    }
  }
}
```

`input` e `output` são obrigatórios. `count` é opcional e vale 1 por padrão. `tool` e `byproducts` são opcionais. Como alternativa a `byproducts`, informe `loot_table` e, se necessário, `loot_tool` com `NORMAL`, `PICK`, `SILK` ou `SHEARS`. O desgaste é calculado pela durabilidade máxima da ferramenta.

Preços explícitos têm prioridade no cálculo nominal. Transformações configuradas têm prioridade sobre a estimativa nominal nativa da saída. A trava de aquisição continua considerando rotas nativas conhecidas. IDs desconhecidos, entradas inválidas, duplicatas e ciclos de transformação são registrados e ignorados conforme o caso. O servidor lê as configurações na inicialização e após recarga bem-sucedida.

### Recursos e regras de dados

Datapacks e mods podem fornecer `data/<namespace>/raw_resource_sources/<nome>.json` com `item`, `score` positivo e `replace` opcional. Com `replace: true`, a fonte substitui a estimativa automática daquele item. Sem essa opção, prevalece a maior oferta observada.

```json
{
  "item": "examplemod:resource",
  "score": 200,
  "replace": true
}
```

Os arquivos em `data/povertycraft/` controlam parâmetros de fontes brutas, famílias econômicas, bônus de receitas e preferências opcionais de ordenação de variantes. Em `item_families.json`, cada família pode listar `items` ou combinar `set` e `patterns` com `{variant}`. Com `same_price: false`, a regra não cria equivalência econômica. Um item não pode pertencer a duas famílias de preço.

`market_transformations/` contém regras de interação de dados, como esculpir abóbora. Seu formato difere do arquivo externo `transformations.json`. Veja o exemplo em [pumpkin_carving.json](../src/main/resources/data/povertycraft/market_transformations/pumpkin_carving.json).

## Persistência e desempenho

O servidor grava `data/povertycraft/raw_prices.json` e `data/povertycraft/derived_prices.json` na pasta do mundo. São caches descartáveis. O primeiro usa uma impressão SHA-256 de recursos e informações de registro relevantes, versões dos mods e versão do algoritmo. O segundo compara entradas, receitas e sobrescritas para atualizar resultados dependentes.

Um checksum não prova a origem de um arquivo, porque qualquer pessoa pode recalculá-lo. Por isso cada cache também leva uma assinatura HMAC-SHA256 (`CacheSigner`). A chave de 32 bytes é gerada na primeira execução em `config/povertycraft/cache.key`, fora do mundo. Um mundo copiado de outra instalação traz assinaturas de outra chave, então seus caches são recalculados em vez de aceitos. Quem copiar essa chave junto com o mundo desfaz a proteção, e ela não deve ser compartilhada. Sem chave utilizável, os caches não são lidos nem gravados e os preços são calculados a cada carga. Mesmo com assinatura válida, o cache derivado só é aceito se todos os preços forem plausíveis (entre 1 e 10¹² centavos, sem valores negativos ou ausentes) e as cotações forem coerentes.

Caches inválidos são reconstruídos. Os logs registram acertos, recálculos, avisos de configuração e tempos das etapas. Ao mudar o algoritmo de recursos brutos, atualize a versão em `RawPriceCache`. Mudanças que alterem o resultado derivado devem atualizar a versão em `DerivedPriceCache` quando a mudança não estiver representada nas entradas do cache.

## Compilação e testes

No Windows, com JDK 25 disponível, execute `.\gradlew.bat build` a partir da pasta do projeto. A tarefa `runClientGameTest` executa os testes de cliente no ambiente de desenvolvimento. O `build` inclui `integrationTestModJar`, que empacota `src/gametest` em um JAR independente.

O plugin Loom está fixado em uma versão estável em `build.gradle`, sem `SNAPSHOT`. O arquivo `gradle/verification-metadata.xml` registra os checksums SHA-256 das dependências e do plugin, e o Gradle recusa artefatos que não coincidam. Ao atualizar o Minecraft, o Fabric, o Loom ou qualquer dependência, regenere o arquivo e revise a diferença antes de aceitá-la:

```powershell
.\gradlew.bat --write-verification-metadata sha256 build runClientGameTest
```

O arquivo foi gerado no Windows. Em outro sistema operacional, o Gradle pode pedir os checksums das bibliotecas nativas dessa plataforma. As assinaturas dos artefatos não são verificadas (`verify-signatures` está desativado).

O mod de teste tem versão própria em `src/gametest/resources/fabric.mod.json`. Ao alterar seus recursos ou contrato, atualize a versão e substitua o JAR usado no ambiente de testes. Consulte o [guia de integração](teste-de-integracao.md).

O projeto usa Mixins para alterar métodos do Minecraft. Ao atualizar a versão do jogo, valide as injeções e execute os testes de cliente. A compatibilidade automática depende dos registros e formatos que o catálogo reconhece.
