LISTA DE TESTES MANUAIS EM JOGO - SCC Fabric (Cobbleverse 1.8.0 / Cobblemon 1.8.4)
=====================================================================================
Gerada em 2026-12-10. Cobre o que a validação estática NÃO consegue provar.
Mundo sugerido: criativo, com pelo menos 2 jogadores para os testes de ACL.
Antes de começar: rode /scc power on se quiser testar energia
(ela fica desligada por padrão).

Como registrar: anote OK / FALHOU por número, com screenshot ou descrição.
Um "FALHOU" aqui vale mais que qualquer harness: mande o número e o que viu.

-------------------------------------------------------------------------------------
A. REDE, CABOS E ENERGIA
-------------------------------------------------------------------------------------
A1. Controller + storage + terminal conectados por cabo: abra o terminal e
    confirme que a rede aparece online e os itens são listados.
A2. Com /scc power on e uma fonte (gerador/bateria): monitore o consumo no
    controller enquanto liga monitor, requisitador, coletor, pedreira etc.
    Cada dispositivo deve cobrar seu custo (relatório de melhorias, item 4).
A3. Cabo entre dois blocos: os braços devem aparecer só nas faces conectadas;
    água no bloco do cabo (waterlogging) não quebra a rede.
A4. Cabo com fachada: aplicar e remover fachada mantém a conexão.
A5. Cabo em Cable Bus com partes instaladas: a face com parte hospedada não
    desconecta o conduíte central.

-------------------------------------------------------------------------------------
B. TERMINAL
-------------------------------------------------------------------------------------
B1. Clique esquerdo/direito/shift em itens da lista: retirar, depositar,
    empilhar; item retirado deve ir para o cursor (relatório item 1).
B2. Com cursor vazio: shift-clique em item da rede deve ir para o inventário.
B3. Encher balde/tanque na mão a partir da rede; com FLUIDS, pedir fluido
    (relatório item 1-3).
B4. Grade de crafting do terminal: montar receita, craftar, refill da rede.
B5. Busca e ordenação do terminal (padrão agora deve ser "amount", sem
    lembrar a busca - relatório item 10).

-------------------------------------------------------------------------------------
C. REQUISITADOR
-------------------------------------------------------------------------------------
C1. Tela: 6 linhas; definir item, quantidade, intervalo, lote, ligar/desligar;
    os valores sobrevivem a fechar e reabrir.
C2. Com terminal na mesma rede: um pedido gera job de crafting.
C3. Linha em modo fluido: o "have" deve contar tanques (mB), não itens, e o
    pedido deve reabastecer o fluido (relatório item 3).
C4. Pedido grande (>1M) e item com componentes (encantado etc.): teto e
    preservação do stack (relatório item 11).

-------------------------------------------------------------------------------------
D. PEDREIRA
-------------------------------------------------------------------------------------
D1. Colocar a pedreira virada para a área, ajustar os campos, aplicar survey,
    ligar. A tela deve mostrar energia, custo e estatísticas.
D2. Área com água/lava:
    - sem cartões: blocos de fluido são pulados;
    - cartão FLUIDS: fluido vai para a rede (tanque) e o bloco é removido;
    - replaceFluids ligado: a borda da área é selada (pedra/cobble) e não vaza
      mais fluido para dentro.
D3. Cartão FILL: minerar pedra -> a posição é repreenchida com filler.
D4. Areia/cascalho acima da área: ao completar a área, os blocos caídos são
    limpos (status "settling" deve aparecer).
D5. Cartão SMELT: minério sai como lingote.
D6. RefillPit: ligar e ver buracos reabastecidos.
D7. Cartão ORBITAL: pedreira orbital gera minérios sem cavar.
D8. Tela da pedreira: aba de estimativa por minério e avisos de estado
    (relatório item 13).

-------------------------------------------------------------------------------------
E. REI / JEI
-------------------------------------------------------------------------------------
E1. Abrir o REI e ver as receitas/categoria SCC.
E2. Transferir receita do REI para o terminal, o requisitador e o crafting
    terminal; o servidor deve validar a grade antes de mexer no estoque.
E3. Tooltip de estoque da rede ao passar o mouse num item (terminal wireless;
    relatório item 8).

-------------------------------------------------------------------------------------
F. WIRELESS E SEGURANÇA
-------------------------------------------------------------------------------------
F1. Terminal wireless + antena + transmissor: linkar e usar à distância.
F2. Multijogador: jogador 2 tenta abrir/usar o terminal wireless do jogador 1.
    Hoje é owner-only no port (relatório item 7: o original permite membros
    confiáveis) - anote o que aconteceu.
F3. Pick rápido do terminal wireless em tecla (relatório item 14).

-------------------------------------------------------------------------------------
G. GUIA, CONFIGURAÇÕES E MÁQUINAS
-------------------------------------------------------------------------------------
G1. Guia: capítulos estelares e seção Powah devem mostrar "indisponível";
    os demais capítulos abrem.
G2. Tela de configurações: cada toggle listado altera o config; reabrir e
    confirmar persistência (relatório item 9).
G3. Processing calculator: combustível por item; overlays de porta no mundo
    (relatório item 2).
G4. Order timeout (F7): definir tempo e ver o lock respeitar; "never" e
    valores > 2h (relatório item 6).
G5. Marcador de máquinas adormecidas no mundo (relatório item 18).

-------------------------------------------------------------------------------------
H. JÁ SABIDAMENTE LIMITADO (não precisa reportar de novo)
-------------------------------------------------------------------------------------
- Energia desligada por padrão (decisão do usuário).
- Soquete Energizante inerte (Powah não existe no Cobbleverse).
- Sistema estelar/cósmico fora de escopo.
- O cabo conecta por porta recíproca por face; o original conecta qualquer
  NetworkNode em qualquer face - decisão pendente de teste.
- Com Sodium, o design do pincel pode não renderizar (validar com e sem).


--------------------------------------------------------------------------
TAREFAS EM ABERTO
- [ ] Rodar a lista no cliente (Cobbleverse 1.8.1) e marcar OK/FALHOU.


===========================================================================
ADENDO 2026-12-12 - itens novos (SCC 1.7.1 / trilha F)
===========================================================================
I. GREAT CRAFTER MULTIBLOCO
I1. Big (3x3): nucleo no centro, 8 Crafter Lattice ao redor, 1 Crafter Spire
    em cada canto. A tela deve mostrar 'formado' e capacidade 9x a do crafter
    da tier; quebrar uma peca deve desformar e zerar a capacidade.
I2. Huge (5x5): 24 lattices + 2 spires empilhadas por canto; capacidade 25x.
I3. Cabo conectado em qualquer lattice/spire formado.
I4. Abrir a GUI do nucleo e conferir slots ocupados / capacidade.

J. COMANDOS E DIAGNOSTICO
J1. /scc profile on, jogar um pouco, /scc profile (janela de relatorio), off, reset.
J2. /scc selftest (jogador) e /scc order (subcomandos/sugestoes).
J3. /scc balance e recarga de datapack (reload) aplicando o balanceamento.

K. RENDER E CLIENTE
K1. Terminal wireless na mao: pose do braco e camada do item (WirelessPose).
K2. Storage: barra/simbolos de preenchimento (StorageFillRenderer).
K3. Tooltip das telas SCC com as cores novas.
K4. Fachada 3D do item (fora da GUI) e chave de x-ray do wrench.
K5. Receitas de mods com chance: o tooltip deve mostrar a chance (ChanceReader).

L. MIGRACAO E SUBREDE
L1. Calculadora legada no mundo: converter e ver o aviso unico no chat/toast.
L2. Interface usada como subrede pelo storage connector (itens e fluidos).

M. MENU DE RECEITA CUSTOMIZADA
M1. Abrir o editor pelo botao da Processing Calculator (agora via menu do servidor).
M2. Botoes de livro proprio / tambem JEI / voltar e link de porta.
