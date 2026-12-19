# Decisões de economia

## Picareta: receita por uso (0.2.x)

O alvo de compra da picareta deixou de supor um carvão por uso. A receita por uso mistura carvão e pedregulho na proporção da estimativa de oferta, 1 : `COMMON_TERRAIN_MULTIPLE` (4): `(carvão + 4 × pedregulho) ÷ 5`, e o alvo é `receita por uso × durabilidade ÷ 1,10`. Com carvão a $0,62 e pedregulho a $0,31, a picareta de madeira custa $19,95 (antes $33,25) e a de pedra $44,30. Só pedra não a paga (recupera cerca de 92%), e minérios mais valiosos que o carvão pagam. Machado, pá e enxada mantêm o alvo antigo (um carvão por uso). A picareta de diamante já supera o alvo pelos ingredientes. O `DerivedPriceCache` passou à versão 4. É uma hipótese de balanceamento para os testers.

## Preço de ferramentas (após a 0.1.14)

O alvo de compra por durabilidade (`carvão × durabilidade ÷ 1,10`), antes restrito à picareta, vale também para machado, pá e enxada de madeira, pedra, cobre, ferro, diamante e netherita. O ouro de cada tipo tem piso igual ao da ferramenta de madeira correspondente. Assim, machado e pá de madeira passam de $0,48 e $0,24 para $33,25. O teste exige que pás e enxadas não se paguem com terra, como a picareta com pedregulho. O machado pode se pagar sozinho por decisão do usuário, mas com o preço atual 59 troncos ($25) ainda não cobrem seus $33,25.

## Diagnóstico do estimador de recursos (após a 0.1.14)

O estimador registra em log, uma vez por tipo, as condições de saque que não modela (hoje `damage_source_properties`, `entity_properties` e `location_check`), que continuam contando como nunca satisfeitas. Uma auditoria de teto lista, por origem, os itens do estágio bruto que chegaram a $5.000,00. Itens de baú e famílias aparecem nela, mas receitas derivadas recalculam muitos deles depois. Os preços não foram alterados por esse diagnóstico.

## Plantas de quebra instantânea (algoritmo `natural-supply-11`)

O fator de esforço (`instant_break_opportunities`, 256 em `raw_rules.json`) deixou de valer só para `SMALL_FLOWERS` e passou a valer para qualquer bloco de dureza zero colocado pela geração do mundo, inclusive de outros mods. Capim, samambaia, plantas altas, vitória-régia e similares caem de dezenas ou milhares de dólares para centavos, mantendo a ordem de raridade entre eles. As fontes de cultivo e renováveis com `factor` manual não recebem o fator.

Uma planta vale pelo fruto ou pelo caule, e não pela semente. `seed_products` em `raw_rules.json` liga cada semente ao seu produto (trigo, beterraba, torchflower, pitcher plant). A semente passa a ter exatamente a pontuação do produto. Sementes de abóbora e melancia ficam fora porque o produto é um caule que não se consome. `item_families.json` iguala `tall_grass` a `short_grass` e `large_fern` a `fern`, itens que só existiam em baús. Os fatores manuais da torchflower e da pitcher plant (sniffer) foram mantidos, mas agora a melhor oferta acessível vale: se a semente só vem de um produto de mob, ela também limita a planta.

## Drops de mobs (algoritmo `natural-supply-12`)

A oferta de qualquer drop de mob, por morte ou por produto gerado, é dividida pelo esforço do mob: `vida × (1 + dano ÷ 10)` relativo ao zumbi (20 de vida, 3 de dano), limitado entre `mob_difficulty_min` (0,5) e `mob_difficulty_max` (100). Os atributos vêm do registro, então valem para mods. Mobs sem lista de spawn usam `unlisted_mob_opportunities` (128, antes 64).

Os produtos gerados em vida ficam em `data/<namespace>/mob_products/<nome>.json`, com `entity`, `table` (tabela de saque), `per_day` e, opcionalmente, `supply` (população fixa) ou `access_item` (população tomada da oferta de um item). A oferta do produto é `população × per_day × mob_product_days (8) × chance na tabela ÷ esforço`. Há arquivos para galinha (ovo), tatu, tartaruga, panda e sniffer. As taxas diárias, o `supply` do sniffer e os 8 dias são hipóteses de balanceamento à espera de testes de jogadores. A seleção de variante da galinha (`entity_properties` só com componentes) não limita o ovo.

Preços medidos (revenda): ovo $0,12, blaze rod $8,51, ender pearl $2,20, gunpowder $0,48, phantom membrane $45,01, totem $40,94, casca de shulker $106,79, breeze rod $28,33, torchflower e pitcher plant $608,81 (antes $5.000), catalisador de sculk no teto. O esforço não considera ataque à distância, por isso a ghast tear ($0,53) ficou barata.

## Regras de coleta por ferramenta (após a 0.1.14)

No survival, além dos troncos (machado), blocos da tag de picareta que exigem a ferramenta correta para dropar (pedra, minérios e similares) só podem ser quebrados com a ferramenta e o nível adequados. A regra usa `Player.hasCorrectToolForDrops` e é verificada no cliente e no servidor. O criativo permanece livre. Terra, areia, folhas e demais blocos não mudam.

O bloco de pedregulho passa a soltar pedregulho com 30% de chance base, com os valores 30%, 40%, 50% e 60% para Fortuna 0 a III (`data/minecraft/loot_table/blocks/cobblestone.json`). A pedra natural continua soltando 1 pedregulho. Os valores conferem com a decompilação do PovertyCraft 1.3.1 (30% mais 10% por nível de Fortuna). A regra limita o rendimento de geradores de pedregulho.

Os preços não foram alterados. A hipótese de $0,30 para o pedregulho e de piso $22,00 para a picareta de pedra, descrita no caso de teste da primeira picareta abaixo, já foi superada pelo balanceamento da 0.1.5. O pedregulho vale $0,31 na revenda, a picareta de madeira custa $33,25 e a de pedra $73,83. A restrição de comprar apenas o nível imediatamente inferior foi descartada: o jogador compra o que o saldo permitir.

## Armaduras de montaria na 0.1.12

A loja identifica armaduras de cavalo e náutilo pelo slot `BODY` e pelas entidades permitidas em `EQUIPPABLE`. Cada tipo ocupa um registro na categoria Combate. As variantes são ordenadas pela proteção, resistência da armadura e resistência a empurrão. Os preços continuam individuais.

## Famílias visuais na 0.1.11

A loja identifica grupos por tags de itens e blocos, padrões dos identificadores e estados do cobre. Os nomes de madeiras são obtidos dos registros de tábuas. Itens sem uma família reconhecida permanecem separados. Os grupos visuais não alteram as cotações.

As ferramentas são ordenadas pela quantidade de tipos de bloco que exigem ferramenta correta e dos quais podem obter o drop. Em caso de empate, a menor durabilidade máxima vem primeiro, seguida pelo identificador. A contagem usa o estado padrão dos blocos. Armaduras são ordenadas pela durabilidade e pelo identificador. O ouro segue esses critérios sem preferência especial.

Para definir uma ordem opcional, substitua `data/povertycraft/shop_variant_order.json` por um datapack. Cada chave é o identificador da família visual. A lista coloca os itens indicados no início, na ordem informada. Os demais mantêm a ordenação automática. O arquivo padrão é vazio.

```json
{"pickaxe": ["minecraft:wooden_pickaxe", "minecraft:golden_pickaxe"]}
```

`item_families.json` continua definindo apenas as equivalências econômicas. Suas regras normalizam recursos e receitas para compartilhar preços quando previsto. Uma família visual pode conter várias equivalências econômicas ou itens com preços independentes.

## Cultivos, oxidação e transporte na 0.1.10

O startup considera os cultivos maduros e as fontes renováveis em `raw_rules.json`. Hastes de abóbora e melancia produzem frutos repetidamente. Cana, bambu, cacto, algas, frutas doces, cacau, bagas brilhantes, fungos e outros recursos têm referências próprias de colheita. Quando a colheita consome o item de replantio, uma unidade é reservada. Os fatores de colheita são hipóteses de balanceamento ajustáveis. Cultivos de sementes do farejador recebem uma referência menor devido ao custo de obtenção das sementes.

A oxidação usa as transições registradas pelo jogo. O cobre encerado considera o custo da cera. As variantes de uma mesma forma compartilham preços quando suas regras de família permitem.

Os minecarts ocupam um registro com as variantes de baú, funil, fornalha e TNT. O preço deriva da receita com o minecart básico e o componente, incluindo o ajuste de processamento e as travas existentes. A seleção mostra a parcela da base. Trilhos comuns, energizados, detectores e ativadores ficam em um registro com preços próprios pelas receitas e pelo rendimento de cada lote.

## Recursos brutos e inicialização na 0.1.7

O servidor calcula os preços brutos na inicialização e após recargas de datapacks. O catálogo derivado é sempre reconstruído a partir dos preços brutos e das receitas carregadas. Os preços permanecem fixos entre recargas.

O estimador lê dados de todos os namespaces. Ele percorre as features referenciadas pelos biomas, as regras de terreno, as tabelas de loot, os grupos de mobs dos biomas e estruturas, cultivos maduros, pesca e baús. A maior oferta estimada entre fontes comparáveis representa a fonte de referência. A quantidade de biomas não multiplica a oferta.

O modelo usa aproximações determinísticas. Contagens de veios e tentativas vêm dos dados. A extração de árvores, a propagação de flores, os grupos de mobs, os cultivos, geodos, baús e pesca usam fatores de esforço configuráveis em `data/povertycraft/raw_rules.json`. O modelo inclui oportunidades de regeneração de folhagem e geodos e suaviza a frequência de drops raros de mobs. Os fatores são hipóteses de balanceamento e merecem validação em jogo. O cálculo não usa a seed, o histórico do jogador ou o rendimento de fazendas construídas.

A curva usa carvão a $0,62 e diamante a $200,00 como referências, com teto de $5.000,00. Terrenos comuns usam quatro vezes a oferta de referência do carvão. Itens sem fonte reconhecida e sem receita conhecida recebem essa referência comum. Resultados de receitas sem fonte natural reconhecida ficam a cargo do cálculo derivado. Itens administrativos conhecidos e ovos de invocação são excluídos da referência comum.

O leitor de loot considera pesos, probabilidades e contagens usuais, com ferramentas de referência e sem Fortuna ou Saque. Condições e tipos de geração personalizados podem exigir uma fonte explícita. O leitor usa os dados dos recursos e os vínculos de registros. Alterações feitas exclusivamente por código em tempo de execução podem exigir configuração adicional. Receitas cujo resultado depende de componentes, como clonagem de mapas, exigem tratamento específico.

### Fontes fornecidas por outros mods

Um mod ou datapack pode adicionar um arquivo em `data/<namespace>/raw_resource_sources/<nome>.json` com o item e a oferta equivalente na escala do estimador. O exemplo abaixo substitui as estimativas automáticas desse item.

```json
{
  "item": "example:resource",
  "score": 200,
  "replace": true
}
```

Sem `replace`, prevalece a maior oferta entre a fonte declarada e as fontes detectadas. As fontes são processadas em ordem de identificador. As referências de eventos especiais, como a Estrela do Nether, ficam em arquivos próprios nessa pasta.

### Cache e recarga

O servidor grava somente os preços brutos e a origem de cada estimativa em `<mundo>/data/povertycraft/raw_prices.json`. O SHA-256 inclui a versão do algoritmo, as regras, dados de geração, loot, tags, receitas, fontes declaradas, versões dos mods e vínculos relevantes dos registros. A ordem dos arquivos é estável. A seed não participa do hash.

Com hash e checksum válidos, o servidor reutiliza os preços. Mudanças nas entradas, arquivo ausente ou corrupção causam um novo cálculo. A gravação usa arquivo temporário e substituição atômica quando disponível. Se não for possível usar o cache, o servidor calcula em memória.

As receitas e suas travas são recalculadas na inicialização e após recargas. Ao mudar a lógica do estimador, incremente `ALGORITHM` em `RawPriceCache` para invalidar caches anteriores.

## Regras aplicadas na 0.1.6

Troncos exigem machado no survival, inclusive os colocados pelo jogador. Criativo permanece livre. A regra usa a tag de troncos e é verificada no cliente e no servidor.

A revenda de equipamentos considera a durabilidade restante com a fórmula abaixo. Encantamentos acrescentam valor separadamente. O custo de experiência usa a referência experimental de um centavo por ponto de XP e estima o gasto de níveis e lápis-lazúli pelo custo mínimo de encantamento. O custo exato de uma sessão de encantamento não pode ser recuperado do item.

Livros encantados têm ofertas por encantamento e nível. Poções usam a rota mais barata entre as receitas de alquimia disponíveis, com reagente dividido por três e combustível dividido por sessenta por etapa. Os valores provisórios de conteúdo de baldes ficam em `recipe_balance.json`. Água e leite revendem pelo valor do balde vazio. Os demais conteúdos incluem sua parcela.

A cocção considera os combustíveis reconhecidos pelos dados vanilla e os recipientes devolvidos. A fogueira não consome combustível por unidade. A produção que usa parte do próprio resultado como combustível considera a saída líquida.

A loja agrupa ofertas por categoria e permite selecionar variante e quantidade antes da compra. O servidor valida a oferta e o total. A quantidade não altera o preço unitário.

## Balanceamento experimental 0.1.5

O carvão tem referência de revenda de $0,62 e o diamante de $200,00. A curva usa teto suave de $5.000,00. Na 0.1.5, os demais recursos naturais ainda usavam valores de referência manuais. A 0.1.7 substitui essa tabela pelo estimador de fontes.

Para picaretas comuns, o preço de compra tem como piso a receita de ingredientes e os bônus existentes. A meta adicional corresponde à receita de uma vida útil minerando carvão dividida por 1,10. Quando o custo dos ingredientes excede essa meta, prevalece o preço derivado dos ingredientes. A picareta de ouro mantém a precificação pelos ingredientes e pelo bônus de utilidade, com piso de compra igual à meta da picareta de madeira e superior à receita de pedra obtida durante sua vida útil. A ferraria inclui a ferramenta-base, a barra e o molde consumido. O molde de melhoria de netherita usa como referência sete diamantes e netherrack.

O teste inicial exige que uma picareta comum não pague sua própria substituição minerando apenas pedregulho. A restrição adicional de conseguir comprar somente o nível imediatamente inferior ainda precisa ser decidida. Trocas de aldeões permanecem inalteradas.

## Revenda de equipamentos com durabilidade

Regra aplicada na 0.1.6. A loja vende equipamentos novos. Na revenda, usar a cotação de um equipamento novo e a durabilidade efetiva do item entregue pelo jogador.

`revenda = cotação de venda do item novo × (0,30 + 0,70 × durabilidade restante / durabilidade máxima)`

Um item novo conserva 100% da cotação. Perto do fim da durabilidade, a revenda se aproxima de 30%. Reparar recupera valor até a cotação de venda do item novo. Os ajustes de encantamento são avaliados separadamente.

Inventário 2×2, bancada 3×3 e Fabricador devem compartilhar a mesma regra. O servidor usa o estado de cada item para calcular tanto a previsão quanto a venda efetiva.

## Teto de revenda para encantamentos

Regra aplicada na 0.1.6. Encantar agrega valor pelo resultado, pois a mesa consome lápis-lazúli e níveis de experiência. O preço de compra do equipamento básico por si só não limita a revenda da versão encantada.

Se a loja oferece o resultado encantado ou existe uma rota equivalente que usa equipamento e encantamentos comprados, a revenda deve ficar abaixo do custo da rota comprável mais barata. A cotação é determinada pelas características do item e pelas rotas disponíveis, de modo que equipamentos iguais tenham o mesmo preço.

## Ofertas de livros, baldes e poções

Regra aplicada na 0.1.6. A compra de um item com conteúdo usa a soma da cotação de compra do item-base e da cotação de compra do conteúdo. A oferta discrimina as duas parcelas e entrega o item completo. Na revenda, cada parcela tem sua própria cotação.

- **Livros.** O livro simples tem uma oferta própria. A loja distingue os livros encantados pelo encantamento e pelo nível. A oferta cobra um livro e o conteúdo correspondente. Ao avaliar um livro com vários encantamentos, contar o livro apenas uma vez.
- **Baldes.** A compra de um balde cheio soma o preço do balde vazio e o preço do conteúdo. Baldes vazios, de água e de leite têm o mesmo preço de revenda. A venda do balde cheio consome o recipiente e o conteúdo.
- **Poções.** A compra separa o frasco vazio do conteúdo. A variante do conteúdo distingue a combinação de efeitos, os níveis, a duração e a forma de uso. O frasco vazio também tem sua própria cotação.

Em conversões que devolvem um recipiente, considerar o recipiente devolvido junto com as demais saídas para limitar o valor total de revenda.

## Insumos e combustível do processamento

### Alquimia

Separar o frasco do conteúdo. O valor do conteúdo deriva de uma rota válida de alquimia para a variante, incluindo os reagentes de todas as etapas e o combustível de cada uma. Ler o insumo, o reagente e os componentes do resultado nas receitas `minecraft:brewing`. Usar como referência um lote cheio de três saídas, com o reagente e o combustível rateados pelo lote. Assim, a cotação de uma variante permanece fixa quando o jogador prepara quantidades diferentes.

Na configuração vanilla, um pó de blaze fornece vinte operações. Em lote cheio, a parcela de combustível de uma etapa representa 1/60 de um pó por frasco. A poção de força também usa pó de blaze como reagente em uma das etapas, somado à parcela de combustível. Considerar outras etapas, como prolongar a duração ou mudar a forma para arremessável ou persistente.

### Cocção e outras estações

Na versão 0.1.3, o catálogo já lê fornalha, alto-forno, defumador e fogueira, além de cortador de pedra e transformações de ferraria. As receitas de cocção entram na trava de revenda com seu ingrediente e seu rendimento. O combustível ainda fica fora desse cálculo.

Incluir o custo líquido do combustível por unidade processada em fornalha, alto-forno e defumador. O rendimento da referência deve usar a duração efetiva da queima e a velocidade na estação, conforme os dados do jogo. Descontar a revenda de recipientes devolvidos, como o balde vazio depois de usar lava. Quando a fogueira oferece o mesmo resultado, ela fornece uma rota sem combustível adicional por unidade. Cortador de pedra e ferraria usam os insumos da receita sem custo de queima.

Para a cotação e a trava, comparar as rotas reais disponíveis para o mesmo resultado, incluindo as entradas, o combustível e todas as saídas recuperáveis. O catálogo pode usar a rota válida mais barata como referência, em vez de depender da procedência de cada item.

### Caso de teste do carvão vegetal

A revenda do carvão vegetal deve render menos do que a rota mais barata de comprá-lo indiretamente, adquirindo os troncos e o combustível na loja. Considerar todos os troncos aceitos e os combustíveis disponíveis, inclusive quando a produção reabastece a própria fornalha.

Com a fornalha já abastecida, um carvão vegetal processa oito troncos em oito carvões. Reservar um carvão para o lote seguinte deixa sete para venda. Usar essa saída líquida na comparação e manter a mesma cotação unitária para carvão idêntico.

Exemplo ilustrativo. Se oito troncos coletados rendem $64.00 quando vendidos crus e custam $80.00 na loja, sete carvões a $9.50 rendem $66.50. Nesse cenário, processar os próprios troncos aumenta a receita em $2.50, enquanto comprar os oito troncos e processá-los dá prejuízo de $13.50. O exemplo serve para validar o equilíbrio e não define uma cotação fixa do carvão vegetal.

## Escultura de abóbora

A partir da 0.1.13, a abóbora esculpida usa a abóbora como insumo, o desgaste de um uso da tesoura e o desconto do valor das sementes devolvidas. A quantidade de sementes é lida da tabela de saque `minecraft:carve/pumpkin`. O desgaste usa o preço de compra da tesoura dividido pela durabilidade máxima. Sobre o custo líquido incide o bônus de processamento já configurado.

Para evitar que as sementes, cujo preço deriva da própria abóbora, consumam o valor da escultura, a soma de seus preços de venda fica limitada à parcela do bônus de processamento contida no preço da abóbora. O teto por semente é arredondado para baixo em centavos. Esse teto também vale para as sementes vendidas separadamente. A trava de revenda considera a compra dos insumos e o valor recuperável das sementes.

A regra está em `data/povertycraft/market_transformations/pumpkin_carving.json`. Alterações nesse arquivo participam do hash do cache. Na inicialização, o catálogo lê a regra e recalcula as cotações derivadas.

## Compatibilidade por configuração

Desde a 0.1.14, o servidor lê arquivos opcionais em `config/povertycraft/compatibility/<nome>/`. O nome da pasta é livre. Cada pasta pode conter `catalog.json`, `transformations.json` ou ambos. Os arquivos são lidos ao iniciar o mundo e após um `/reload` bem-sucedido.

Exemplo de `catalog.json`

```json
{
  "version": 1,
  "items": {
    "examplemod:tin_ore": { "sell": 12.00 },
    "examplemod:tin_ingot": { "sell": 13.50, "buy": 16.88 }
  }
}
```

`sell` é o valor recebido pelo jogador e `buy` é o preço pago na loja. Use valores positivos com até duas casas decimais. Sem `buy`, aplica-se a margem padrão de 25%, arredondada para cima. O preço configurado serve de referência para receitas dependentes. As equivalências econômicas de `item_families.json` continuam valendo para todos os membros da família.

Exemplo de `transformations.json`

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

`tool` e `byproducts` são opcionais. Como alternativa a `byproducts`, use `loot_table` com o identificador de uma tabela de saque e, se necessário, `loot_tool` com `NORMAL`, `PICK`, `SILK` ou `SHEARS`. O leitor de saque suporta o mesmo subconjunto usado pelo catálogo vanilla. As quantidades de saída e insumos são por operação. O desgaste usa a durabilidade máxima da ferramenta.

Um preço explícito tem prioridade sobre a transformação. Uma transformação configurada tem prioridade no cálculo nominal da saída. A trava de aquisição continua considerando as rotas conhecidas, inclusive receitas nativas. Se uma revenda configurada exceder o limite de uma rota conhecida, a loja limita a revenda e registra o aviso. Identificadores ausentes, entradas inválidas, duplicatas e ciclos explícitos de transformação são registrados e ignorados.

O cache de recursos brutos permanece em `data/povertycraft/raw_prices.json` do mundo. O cache de etapas derivadas fica em `data/povertycraft/derived_prices.json`. O servidor compara os preços e as assinaturas das receitas, incluindo transformações e rotas reversíveis, e recalcula os resultados afetados pelas alterações. O log informa os tempos das etapas. Um cache inválido é descartado e reconstruído. A configuração descreve as operações conhecidas e não executa código de outros mods.

## Organização da loja

Até a 0.1.10, `data/povertycraft/item_families.json` definia os grupos do catálogo e as equivalências de preço. A partir da 0.1.11, o arquivo é usado apenas para equivalências de preço. O servidor identifica e envia os grupos visuais separadamente.

Cada regra com `same_price` ativo compartilha a melhor oferta natural observada entre seus membros. O estimador usa a maior oferta individual sem somar as espécies ou cores. As receitas e seus insumos usam a mesma equivalência, e a cotação final é compartilhada. Regras com `same_price: false` preservam os preços individuais.

Troncos do mundo normal compartilham uma cotação. Caules do Nether ficam em um grupo de preço próprio devido às diferenças de combustibilidade. Ferramentas, placas de pressão de materiais com comportamentos distintos e baldes com conteúdos diferentes preservam suas cotações. As equivalências econômicas podem ser ampliadas no arquivo de famílias. O hash do cache inclui esse arquivo.

Na 0.1.8, a tela se chama Loja e usa ofertas em duas colunas, ícones, preços, abas de categoria e rolagem. A busca e a seleção de quantidade e variante continuam disponíveis.

Os grupos são ordenados pelo nome exibido no idioma do cliente. A comparação ignora acentos e maiúsculas na primeira etapa. Empates usam o nome completo e o identificador do grupo. Para variantes sem ordem definida pelo servidor, a loja usa o nome, o identificador do item e os identificadores de encantamento ou poção como critérios adicionais. A ordem por nome pode mudar entre idiomas.

Regra aplicada na 0.1.6. Dividir as ofertas por categoria. Selecionar um item abre os controles para escolher a quantidade e, quando houver, a variante estética ou de conteúdo. Mostrar o total antes de confirmar. A quantidade multiplica a cotação unitária, com o mesmo valor por unidade dentro ou fora de uma pilha.

A validação do catálogo e da jogabilidade permanece focada no vanilla. A compatibilidade com outros mods fica para depois dessa validação.

## Caso de teste da primeira picareta

No Reborn 0.1.3, a picareta de madeira custa $12.08 e o pedregulho rende $1.00 na venda. Com 59 usos, a receita bruta de uma picareta minerando pedra pode chegar a $59.00. O cálculo da picareta de pedra também precisa de atenção, pois o custo dos ingredientes resulta em uma oferta mais barata do que a de madeira.

O original vendia a picareta de madeira por $105 e a de pedra por $600. Sua regra de coleta entregava um pedregulho ao minerar pedra com a picareta apropriada. Ao minerar o próprio bloco de pedregulho, a chance base era de 30%, com aumento pela Fortuna. A redução do drop no pedregulho não cobre a mineração de pedra natural.

Hipótese histórica (0.1.3), superada pelas cotações atuais descritas no início deste arquivo. Avaliar pedregulho a $0.30 na revenda e um piso de compra de $22.00 para a picareta de pedra. Um ciclo de 59 blocos renderia $17.70, permitindo repor a picareta de madeira a $12.08 e acumular $5.62 para a melhoria. Validar em mundo novo uma fonte de renda coletável com a mão e evitar que o preço de ferramenta superior fique abaixo do de madeira só por causa dos materiais.
