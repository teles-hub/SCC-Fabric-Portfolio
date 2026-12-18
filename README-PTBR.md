# SCC Fabric — Port não oficial

**Port independente e não oficial do SCC – Super Cool Calculator para Minecraft 1.21.1.**

> Versão em inglês: [README.md](README.md).

O resumo do port não oficial do mod *SCC – Super Cool Calculator* (criado por XxRonaldxX, licença MIT) para Minecraft 1.21.1/Fabric, escrito em Java 21. Inclui redes de cabos, armazenamento, terminais, análise de receitas e autocrafting. O build limpo foi executado com sucesso. A versão `1.7.1-fabric+cv1.8.0` está disponível nas [GitHub Releases](https://github.com/teles-hub/SCC-Fabric-Portfolio/releases/tag/v1.7.1-fabric-cv1.8.0); o JAR remapeado também está disponível na raiz do repositório.

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-green)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/Mod%20Loader-Fabric-blue)](https://fabricmc.net/)
[![Java](https://img.shields.io/badge/Java-21-orange)](https://www.oracle.com/java/)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Status](https://img.shields.io/badge/Status-In%20development-yellow)](#14-limita%C3%A7%C3%B5es-atuais)

## 1. Sobre o projeto

O SCC Fabric adapta os sistemas não-combativos do **SCC – Super Cool Calculator** ao ecossistema de mods do Fabric. O mod original foi criado para NeoForge por **XxRonaldxX** e é distribuído sob a licença MIT.

Este repositório contém a publicação do código-fonte dessa adaptação: análise de receitas, logística e redes de cabos, blocos de armazenamento, terminais, infraestrutura de autocrafting e um processador opcional para o Campfire Pot do Cobblemon.

Este é um **port independente e não oficial**. O autor original, XxRonaldxX, autorizou expressamente a continuidade deste port, mas este projeto não é uma release oficial e não é endossado ou suportado oficialmente por ele.

## 2. Projeto original e créditos

| Papel | Crédito |
|---|---|
| Projeto original | **SCC – Super Cool Calculator** |
| Criador original | **XxRonaldxX** |
| Plataforma original | NeoForge, Minecraft 1.21.1 |
| Licença original | MIT |
| Port e adaptação para Fabric | **Cauê Teles** |

Links confirmados do trabalho original:

- Código-fonte e issue tracker (original): https://github.com/xXxRonaldxXx/SuperCoolCalculator
- Página no CurseForge indicada pelo projeto original: https://www.curseforge.com/minecraft/mc-mods/scc-super-cool-calculator
- Issue tracker do port: https://github.com/teles-hub/SCC-Fabric-Portfolio/issues

Toda a autoria original permanece com XxRonaldxX. A autorização para continuar o port não implica parceria, endosso oficial ou suporte oficial.

## 3. Objetivo e escopo

O objetivo é preservar as ideias centrais do mod original enquanto se reconstrói a camada específica da plataforma para Fabric. O port foca no subconjunto não-combativo e **não** é uma restauração um-para-um completa de todas as features do upstream.

Ambiente-alvo:

- Minecraft **1.21.1**
- Alvo de bytecode Java **21**
- Fabric Loader **0.19.5+** e Fabric API **0.116.18+**
- Cobblemon **1.8.4** / Cobbleverse **1.8.0** usado como perfil de compatibilidade
- Integrações opcionais sugeridas nos metadados: JEI, EMI, REI, Jade e Accessories

## 4. Sistemas de armazenamento

O código inclui blocos de armazenamento de itens, upgrades de tier e conectores de armazenamento, com dados de registro e receitas para os tiers disponíveis. O conjunto de dados foi checado estaticamente quanto a registros válidos e referências de receita.

Transações de item, fluido e energia em runtime não foram exercitadas em um mundo jogável.

## 5. Rede e infraestrutura de cabos

O port inclui blocos de cabo, um cable bus, conectores, blocos de rede e endpoints wireless. Os dados publicados usam o identificador registrado `scc:network_cable`, e as auditorias estáticas não reportaram referências de cabo quebradas.

Travessia de rede ao vivo, comportamento de transferência e distribuição de energia fazem parte do escopo de validação em jogo em andamento.

## 6. Sistema de receitas

O conjunto ativo contém receitas shaped, shapeless, de upgrade de armazenamento e de facade. Registro de receitas, tratamento de ingredientes e helpers de compatibilidade fazem parte do código.

JEI e EMI são pontos de integração opcionais; o comportamento em runtime não foi verificado numa sessão de cliente.

## 7. Autocrafting

O código inclui agendamento, journaling, reserva de materiais, barreiras de salvamento e infraestrutura relacionada à recuperação. Verificações de invariantes foram aplicadas às regras de ordenação e durabilidade durante o desenvolvimento.

Nenhum job de autocrafting de ponta a ponta foi executado num mundo Minecraft real.

## 8. Integração com Cobblemon

Um processador SCC para o Campfire Pot do Cobblemon é implementado pelo contrato de processador do projeto, usando `SavedData` para o estado da operação e reflexão para compatibilidade com a API do Cobblemon. A API do Cobblemon 1.8.4 foi conferida contra o artefato binário durante o desenvolvimento.

Nenhuma interação de cozimento ou com o Campfire Pot foi realizada em jogo. Limitações conhecidas do caminho de salvamento permanecem: não há fsync nem garantia de transação atômica, e journals acima do máximo configurado podem se perder ao carregar.

## 9. Interfaces e terminais

Classes de terminal, menu e tela e sua cobertura de receitas estão presentes no código. O código também contém o Calculator Controller, os monitores de cálculo/crafting/armazenamento, o Chisel Calculator e o Design Brush, com seus menus, telas e previews. Abertura de GUI, sincronização e interação do jogador não foram testadas com um cliente conectado.

## 10. Stack de tecnologia

| Tecnologia | Uso |
|---|---|
| Java 21 | Linguagem e alvo de bytecode |
| Fabric Loader / Fabric API | Runtime do mod |
| Fabric Loom / Gradle | Build e ferramentas de dependência |
| Mapeamentos do Minecraft 1.21.1 | Mapeamentos de desenvolvimento |
| Cobblemon 1.8.4 | Integração opcional do Campfire Pot |
| JEI / EMI / REI / Jade / Accessories | Pontos de compatibilidade opcionais |
| Python e PowerShell | Harnesses de validação estática usados durante o desenvolvimento |

## 11. Desenvolvimento e validação

O desenvolvimento usou worktrees isolados, harnesses estáticos automatizados e verificações de startup headless do servidor. Resultados registrados incluem:

- Um build Gradle bem-sucedido a partir do checkout público limpo: `./gradlew build`, com alvo de bytecode Java 21.
- 84 harnesses automatizados e 6 auditorias estáticas, todos reportando zero falhas no workspace privado de desenvolvimento.
- Startup headless do Fabric chegando a `Done`, sem tags SCC quebradas ou referências de cabo inválidas.
- Startup headless parcial com mods, usando um conjunto reduzido; as mensagens restantes foram atribuídas aos data fixers do Cobblemon upstream.

Essas checagens foram feitas no workspace privado de desenvolvimento. Os scripts de harness e as ferramentas de auditoria não estão incluídos nesta árvore pública, então visitantes não conseguem reproduzi-los a partir deste checkout. O workflow do GitHub Actions está versionado em `.github/workflows/build.yml` na raiz do repositório e está ativo; execuções recentes na `main` concluíram com sucesso e enviam o JAR remapeado como artifact de build (`upload-artifact@v4`).

O build público foi executado com JDK 27 disponível na máquina de build, enquanto a configuração do Gradle manteve o alvo de bytecode Java 21; um toolchain JDK 21 não estava instalado localmente.

São checagens de build e headless. A validação em jogo é parcial: o mod compila, abre e funciona no Minecraft 1.21.1 (Fabric), mas nem todas as funcionalidades foram testadas ainda.

## 12. Desenvolvimento assistido por ferramentas

Ferramentas de codificação assistida por IA, incluindo OpenCode e assistentes de código, foram usadas para apoiar análise de código, implementação, documentação e revisão. As sugestões foram revisadas e conferidas contra os requisitos do projeto e as checagens automatizadas antes de serem incorporadas.

O trabalho continua sendo um port e adaptação conduzido por humanos; ferramentas de IA não são creditadas como autoras do projeto original.

## 13. Compilando do código-fonte

Clone o repositório e rode o Gradle Wrapper:

```powershell
.\gradlew.bat build
```

```bash
./gradlew build
```

O script de build mira bytecode Java 21 e, no `check`, resolve o artefato da API do Cobblemon do Modrinth para verificar a compatibilidade binária da API. Nenhum JAR de terceiros é commitado: o repositório mantém quatro arquivos `.class` dos helpers independentes (`AnalysisJob`, `Consumption`, `ItemGraph`, `StackKey`) em `source/src/main/resources` e o JAR remapeado do próprio mod na raiz.

### Layout do código

| Pacote | Responsabilidade visível no código |
|---|---|
| `de.scc.calculator.api` | Costuras públicas usadas por integrações opcionais e terminais |
| `de.scc.calculator.calc` | Recipe book, fontes de receita, motor de cálculo, plano de craft e os helpers independentes `StackKey`, `ItemGraph`, `AnalysisJob` e `Consumption` |
| `de.scc.calculator.client` | Ciclo de vida do cliente, telas e transfer handler do JEI |
| `de.scc.calculator.compat` | Integrações opcionais, incluindo o processador do Campfire Pot do Cobblemon |
| `de.scc.calculator.network` | Cabos, armazenamento, menus, fila de jobs, payloads e lógica de reserva/escrow |
| `de.scc.calculator.platform` | Adaptadores e registros do lado Fabric |
| `de.scc.calculator.recipe`, `.registry`, `.data`, `.hooks`, `.mixin` | Adaptadores de receita, registro, dados de balanceamento, hooks de evento e o mixin |

Os recursos em `source/src/main/resources` contêm metadados do mod, registros, receitas, arquivos de idioma, texturas e fontes empacotadas com seus avisos OFL.

### Verificação reproduzível

Os comandos abaixo foram executados a partir de um clone novo do repositório público. `build` compila todas as fontes e roda `check`; `check` depende de `verifyCobblemonBinaryApi`, que baixa o JAR do Cobblemon 1.8.4 do Modrinth para o cache do Gradle e usa o binário `javap` local para verificar 14 assinaturas de método/campo. O JAR baixado é dependência só de inspeção e nunca é empacotado no JAR do mod.

```powershell
.\gradlew.bat build --console=plain --no-daemon
```

```bash
./gradlew build --console=plain --no-daemon
```

Resultado observado neste checkout: `BUILD SUCCESSFUL`, incluindo `compileJava`, `jar`, `remapJar`, `check` e as 14 asserções da API binária do Cobblemon. A máquina de build tinha JDK 27 instalado; o Gradle continuou compilando com `options.release = 21`. O workflow do GitHub Actions está ativo em `.github/workflows/build.yml` (raiz do repositório); a validação em jogo é parcial (o mod compila, abre e funciona, mas nem todas as funcionalidades foram testadas ainda).

## 14. Limitações atuais

- A validação em jogo é parcial: o mod compila, abre e funciona no Minecraft 1.21.1 (Fabric), mas nem todas as funcionalidades foram testadas ainda.
- Crafting, transações de armazenamento, rede de cabos, comportamento wireless e cozimento no Cobblemon continuam sem teste em gameplay.
- As integrações opcionais com JEI, EMI, Jade e Accessories, e o perfil completo do modpack Cobbleverse, não foram verificados em runtime.
- As mensagens do data fixer do Cobblemon observadas num startup parcial com mods são externas ao SCC.
- Implementações Java independentes dos helpers de stack-key, item-graph, analysis-job e consumption estão incluídas. Foram escritas a partir dos contratos usados pela árvore pública, sem reutilizar bytecode original ou dumps internos de bytecode, e permitem que um checkout limpo compile.
- O projeto está em desenvolvimento ativo e não é uma release pronta para produção.

## 15. Licença e atribuição

O projeto SCC original é licenciado sob a MIT License. O aviso de copyright original, `Copyright (c) 2026 XxRonaldxX`, é preservado no arquivo [LICENSE](LICENSE) e nos metadados do mod.

As fontes empacotadas são distribuídas sob a SIL Open Font License 1.1; seus avisos estão incluídos em `source/src/main/resources/assets/scc/font/licenses/`.

Port e adaptação: **Cauê Teles**.

## 16. Aviso

O SCC Fabric é uma adaptação não oficial e mantida de forma independente, expressamente autorizada por XxRonaldxX a continuar o port. Não é afiliado, endossado ou suportado oficialmente por ele. Todos os conceitos originais e a propriedade intelectual aplicável permanecem creditados aos seus respectivos criadores.

## 17. Distribuição e reporte de bugs

Este port é distribuído apenas pelo GitHub: o repositório de código-fonte e as GitHub Releases. Não há planos de publicá-lo no CurseForge ou no Modrinth.

Reporte bugs específicos do Fabric e problemas do port no [issue tracker do port](https://github.com/teles-hub/SCC-Fabric-Portfolio/issues), não no issue tracker do projeto original.
