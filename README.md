# PovertyCraft Reborn

Mod para Minecraft Java com uma economia baseada na coleta, no processamento de recursos e em uma loja. A fabricação nas grades 2×2 e 3×3 foi substituída pela venda dos itens colocados nelas.

Esta é uma recriação independente inspirada no [PovertyCraft original, de lukeyshrimp](https://www.minecraftforum.net/forums/mapping-and-modding-java-edition/minecraft-mods/1283693-1-3-2-povertycraft-beta-1-3-1-looking-for-modder). O criador original autorizou a continuação, o uso do nome PovertyCraft Reborn e o compartilhamento com a comunidade, mediante crédito.

O código foi desenvolvido do zero para versões recentes do Minecraft, com uso predominante de ferramentas de programação agêntica.

## Requisitos

- Minecraft Java Edition **26.4**
- Fabric Loader **0.20.1** ou superior
- Fabric API **0.169.3** ou superior
- Java **25** ou superior

## Instalação

1. Instale o Fabric Loader para a versão indicada do Minecraft.
2. Coloque o JAR do PovertyCraft Reborn e o Fabric API na pasta `mods` da instalação.
3. Em um servidor dedicado, instale ambos no servidor e nos clientes que se conectam a ele.

O JAR `povertycraft-integration-test` é destinado aos testes de desenvolvimento e registra itens e abas próprios. Ele não é necessário para jogar.

## Como jogar

- Pressione **R** para abrir a loja. A tecla pode ser alterada nos controles do Minecraft.
- Navegue pelas origens e categorias ou use a busca. Ao selecionar um item, escolha sua variante e quantidade para comprar.
- Coloque itens na grade do inventário ou da bancada e use **Vender**. A interface mostra a previsão da venda e o saldo atual. Itens sem cotação vendável permanecem na grade. Shulker boxes e bundles com itens dentro e bestas carregadas não podem ser vendidos, para que o conteúdo não seja perdido. Esvazie-os antes; vazios, eles são vendáveis. O Crafter segue a mesma regra.
- O saldo também aparece na tela de jogo. Ao morrer, parte dele é perdida conforme a dificuldade.
- Para coletar troncos na sobrevivência, use um machado. Pedra e minérios exigem a picareta e o nível corretos, e o bloco de pedregulho solta pedregulho com 30% de chance (Fortuna aumenta). O modo Criativo mantém o acesso normal aos blocos.
- O bloco Crafter vende automaticamente itens ao proprietário que o colocou. A venda ocorre a cada 100 ticks de jogo enquanto o bloco estiver sendo processado.

Os preços são calculados no servidor a partir de fontes naturais, receitas e regras de balanceamento. Ferramentas usadas, encantamentos, poções e recipientes têm tratamento próprio. Fornalhas e outras estações de processamento continuam funcionando quando não são a grade de fabricação ou o Crafter.

## Configuração e desenvolvimento

Preços e transformações de itens podem ser ajustados por arquivos em `config/povertycraft/compatibility/`. Consulte a [documentação técnica](docs/documentacao-tecnica.md) para os formatos, a ordem de aplicação e as limitações.

Para compilar no Windows, use o wrapper do Gradle com um JDK 25 disponível.

```powershell
.\gradlew.bat build
.\gradlew.bat runClient
.\gradlew.bat runClientGameTest
```

O `build` gera o JAR de produção e o JAR separado de integração em `build/libs/`. Os testes de cliente exigem um ambiente gráfico compatível. Veja o [guia do mod de teste](docs/teste-de-integracao.md) e as [decisões de economia](docs/decisoes-de-economia.md) para contexto adicional.

## Uso de IA

Este projeto foi desenvolvido com uso intenso de ferramentas de inteligência artificial (Claude Code e Codex) para escrever código, testes e documentação. As decisões de design, a direção e a revisão são do mantenedor. Mesmo com testes automatizados, o código pode conter erros, e os preços da economia ainda são hipóteses de balanceamento. Relate problemas pelo repositório.

## Licença e créditos

**Criador do PovertyCraft original** — lukeyshrimp. Agradecemos a autorização para dar continuidade ao projeto e compartilhá-lo com a comunidade.

### Diretriz sobre apostas

Conforme a condição apresentada por lukeyshrimp, o projeto deve permanecer livre de associação com mecânicas de apostas, inclusive em versões somente para cliente e em servidores. Isso inclui cassinos, roleta, jogos de aposta e loot boxes. Recompensas aleatórias de ações normais do jogo, como drops de criaturas, são permitidas.

O código e a documentação próprios deste projeto são disponibilizados sob a [licença MIT](LICENSE). A licença não concede direitos sobre o PovertyCraft original, Minecraft ou outros materiais de terceiros. Minecraft pertence aos seus respectivos titulares.

O Gradle Wrapper é distribuído sob a [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0), com a licença incluída no JAR do wrapper.

## English overview

PovertyCraft Reborn is an independent Minecraft Java mod inspired by lukeyshrimp's original PovertyCraft. The original creator authorized its continuation and sharing with the community, with credit. It replaces crafting-grid recipes with selling items and adds a resource-based shop. It requires Minecraft 26.4, Fabric Loader 0.20.1 or newer, Fabric API 0.169.3 or newer, and Java 25 or newer. Press **R** to open the shop. See the Portuguese sections above for installation and gameplay details.

At lukeyshrimp's request, the project should not be associated with gambling mechanics, including casinos, roulette, gambling games, or loot boxes, in client-only versions or on servers. Random rewards from normal gameplay, such as mob drops, are allowed.
