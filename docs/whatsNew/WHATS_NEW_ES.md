# Changelog

All notable changes to this application will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this application adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Supported section titles:

- Añadido, Cambiado, Corregido, Removido

**Please be aware that this changelog primarily focuses on user-related modifications, emphasizing changes that can
directly impact users rather than highlighting other key architectural updates.**

## [Unreleased]

## [3.25.1 (4654)] - 2026-12-30

### Añadido:

- Cuando Tor puede estar ralentizando la sincronización, Zodl ahora ofrece desactivarlo.

### Cambiado:

- Rediseñamos el aviso de error de conexión con Tor. Si desactivas Tor, seguirá así hasta que lo actives de nuevo.
- La Conversión de Moneda se pausa sin Tor en un servidor público o manual. Verás los montos en ZEC hasta activar Tor o la conexión privada.

### Corregido:

- Corregimos un problema por el que los gestores de contraseñas podían ofrecer guardar tu frase de recuperación.

## [3.25.0 (4637)] - 2026-12-29

### Añadido:

- Añadimos compatibilidad con frases de recuperación de 12 y 18 palabras.
- Añadimos la opción de bloquear un saldo pequeño de Sapling (menos de 0.01 ZEC) o migrarlo igualmente.

### Cambiado:

- Zodl ahora te avisa si falla el servidor, Tor o tu conexión.
- Aceleramos la sincronización y los envíos a través de Tor.

### Corregido:

- Corregimos un cierre de la app en billeteras con historial largo.
- Corregimos problemas con swaps interrumpidos y pagos mostrados como fallidos por error.

## [3.24.0 (4530)] - 2026-12-22

### Añadido:

- Añadimos una forma rápida de migrar tus fondos de Sapling a Ironwood en una sola transferencia. Una forma más privada llegará en una próxima actualización.

## [3.23.0 (4446)] - 2026-12-18

### Añadido:

- Añadimos soporte completo para NU8 con direcciones transparentes poscuánticas (PQ). En Más → Poscuántica, elige qué fondos mover de cada pool. Serán públicos y Zodl avisa antes de usarlos en pagos.
- Añadimos cifrado poscuántico a la conexión privada.

### Cambiado:

- Las nuevas direcciones protegidas no incluyen receptor Sapling.

### Corregido:

- Corregimos los envíos desde Ledger y aclaramos sus mensajes. Actualiza su app Zcash a 3.12.0 o superior.

## [3.23.0 (4116)] - 2026-12-08

### Añadido:

- Añadimos Maya DEX para swaps desde ZEC en Mainnet. Cuando Maya y NEAR Intents ofrecen una cotización, seleccionamos la que te da más. Puedes cambiar de proveedor antes de confirmar.

### Cambiado:

- Las nuevas direcciones protegidas ya no incluyen un receptor Sapling y son más cortas. Las que compartiste antes siguen funcionando.
- Aclaramos la tolerancia de precio en Swap y Pay.

### Corregido:

- Ya no vuelve una cotización anterior mientras se carga una nueva para un swap o pago.

## [3.22.1 (4025)] - 2026-12-16

### Cambiado:

- Actualizamos Zodl para la próxima actualización de la red Zcash (NU8), para que tu billetera siga funcionando después de su activación. Instala esta versión antes de que se active.
- Esta versión todavía no admite direcciones transparentes poscuánticas (PQ) ni sus fondos. El soporte llegará en la próxima actualización de Zodl.

## [3.22.0 (4021)] - 2026-11-30

### Cambiado:

- Actualizamos la Conexión privada para usar varios relés. Solo aparece activa si todos son independientes.

### Corregido:

- Rechazamos las solicitudes de Zcash con más de un pago y mostramos los montos exactos.
- Corregimos el progreso al sincronizar bloques pendientes.
- Verificamos el contenido de las votaciones, solo abrimos enlaces HTTPS y mantenemos la votación disponible si cambian los servidores con Tor desactivado.
- Mejoramos la privacidad al migrar fondos.

## [3.21.2 (3921)] - 2026-11-26

### Cambiado:

- Mostramos con más precisión los saldos menores a 0.001 ZEC en Inicio.
- Ocultamos los montos de las transacciones fallidas en Actividad y facilitamos la identificación de sus íconos.

### Corregido:

- Corregimos el escaneo en CrossPay de códigos QR de pago de Bitcoin con direcciones en mayúsculas, incluidos los de las facturas de BTCPay Server.
- Corregimos un error de sincronización de Slipstream que podía mostrar transacciones confirmadas como fallidas al volver a la app.

## [3.21.1 (3903)] - 2026-11-19

### Añadido:

- Añadimos un botón Máx. en Enviar, Swap y CrossPay que completa todo tu saldo disponible, con las comisiones ya descontadas.
- Añadimos el escaneo de solicitudes de pago en CrossPay. Escanea un código QR de pago de Bitcoin, Litecoin, Ethereum o Solana y completamos la dirección, el activo y el monto por ti.


## [3.21.0 (3881)] - 2026-11-16

### Añadido:

- Añadimos un botón Máx. en Enviar, Swap y CrossPay que completa todo tu saldo disponible, con las comisiones ya descontadas.
- Añadimos el escaneo de solicitudes de pago en CrossPay. Escanea un código QR de pago de Bitcoin, Litecoin, Ethereum o Solana y completamos la dirección, el activo y el monto por ti.

## [3.20.0 (3807)] - 2026-11-09

### Añadido:

- Añadimos una conexión privada que usa OHTTP para ocultar tu dirección IP a los servidores de Zcash.

### Cambiado:

- Las billeteras nuevas y las que usaban el cambio automático de servidor ahora usan Privado de forma predeterminada. Tu servidor personalizado no cambia.
- Elegir servidor ahora ofrece Privado, Público y Manual.

## [3.19.0 (3234)] - 2026-10-29

### Añadido:

- Añadimos compatibilidad con la actualización de red de Zcash (NU7).

### Cambiado:

- La migración privada se pausa hasta la actualización. Si la actualización detiene una migración, te ofrecemos migrar los fondos restantes.

## [3.18.0 (3206)] - 2026-10-23

### Añadido:

- Añadimos las cuentas de solo lectura. Importa una clave de visualización completa pegándola o escaneando un código QR para seguir el saldo y la actividad de una cuenta sin poder gastar desde ella.
- Añadimos la opción de cambiar el nombre y el color de una cuenta de solo lectura, o de eliminarla de la app.

## [3.17.2 (3157)] - 2026-10-20

### Corregido:

- Actualizamos la forma en que Zodl verifica las conexiones seguras con los servidores, en respuesta a un problema de seguridad que afecta a toda la industria y que se dio a conocer recientemente. Te recomendamos actualizar a la última versión lo antes posible.

## [3.17.1 (3155)] - 2026-10-14

### Cambiado:

- Aceleramos la criptografía detrás de las transacciones protegidas y la sincronización en dispositivos de 64 bits.

## [3.17.0 (3149)] - 2026-10-10

### Añadido:

- Añadimos compatibilidad con billeteras de hardware Ledger. Conecta tu Ledger para recibir ZEC y enviarlo con aprobación en tu dispositivo. Puedes elegir qué cuenta de tu Ledger conectar; se puede conectar una cuenta a la vez.

### Cambiado:

- Actualizamos nuestra biblioteca criptográfica para un mejor rendimiento.

## [3.16.0 (2958)] - 2026-10-07

### Añadido:

- Añadimos las tarjetas de regalo. Ve a Más → Canjear tarjeta de regalo, escanea el código QR o pega el enlace, y el ZEC llega directo a tu billetera.
- También puedes canjear tarjetas de regalo creadas en otras billeteras.

## [3.15.0 (2852)] - 2026-09-28

### Añadido:

- Añadimos la exportación de claves de visualización en Configuración Avanzada, con opciones de código QR y texto de la clave.

### Cambiado:

- Actualizamos Coinholder Polling para admitir el protocolo de votación más reciente.

## [3.14.0 (2738)] - 2026-09-16

### Añadido:

- Añadimos soporte para coinholder polls con hasta 50 preguntas.

### Cambiado:

- Hicimos más rápido el envío de tus votos en las coinholder polls.

## [3.13.0 (2705)] - 2026-09-15

### Añadido:

- Añadimos Dash, Bitcoin Cash, ZEC en Solana y ZEC en NEAR a Swap y CrossPay.
- Añadimos todas las monedas fiduciarias de CoinMarketCap a Conversión de Moneda.

### Cambiado:

- Añadimos una advertencia de reembolso para transacciones de Swap y CrossPay inferiores a $300.
- Incluimos el estado de conexión de Tor en los correos de soporte.

### Corregido:

- Corregimos los recordatorios de respaldo que quedaban ocultos por avisos de migración o error.

## [3.11.0 (2653)] - 2026-09-08

### Añadido:

- Agregamos una opción de Tema de la App, con un tema oscuro negro puro para pantallas OLED.

### Cambiado:

- Hicimos que el cambio automático de servidor sea más estable y confiable.
- Realizamos varias mejoras de seguridad y privacidad.

### Corregido:

- Corregimos un problema por el cual la app podía indicar saldo insuficiente aunque tuvieras fondos.
- Corregimos un problema por el cual la app podía quedarse cargando tras actualizar desde una versión antigua.

## [3.10.2 (2569)] - 2026-08-27

### Añadido:

- Añadimos actualización manual (pull-to-refresh) en Coinholder Polling.

### Cambiado:

- Coinholder Polling es más rápido y fiable en Tor: las votaciones cargan más rápido y el envío de tu voto ya no se bloquea con un servidor lento.
- Coinholder Polling resiste mejor las interrupciones del servicio gracias a fuentes de respaldo.

### Corregido:

- Corregimos bloqueos indefinidos en Coinholder Polling cuando un servidor de votación no estaba disponible.

## [3.10.1 (2512)] - 2026-08-25

### Añadido:

- Añadimos un banner en la pantalla de inicio y una pantalla de seguimiento para un pequeño monto de ZEC que puede quedar en Orchard después de migrar a Ironwood, para que decidas si bloquearlo o moverlo.

### Corregido:

- Corregimos la migración con una billetera Keystone: ahora las migraciones se dividen correctamente en rondas de firma.

## [3.10.0 (2475)] - 2026-08-20

### Añadido:

- Recuperamos Coinholder Polling para que puedas participar en las encuestas de la comunidad Zcash desde tu billetera.

### Cambiado:

- Actualizamos las encuestas para que funcionen con tus fondos migrados a Ironwood.
- La carga de encuestas es más confiable ante fallas del servicio.

### Corregido:

- Corregimos errores al firmar y aceleramos la preparación de firmas con Keystone.

## [3.9.3 (2393)] - 2026-08-17

### Cambiado:

- Mejoramos varios elementos de la interfaz relacionados con las migraciones de Ironwood.
- Ya no solicitamos autenticación biométrica antes de que exista una billetera.

### Corregido:

- Corregimos un problema que impedía que algunas billeteras detectaran fondos disponibles después de la migración.
- Solucionamos problemas que afectaban los saldos, la actividad de transacciones, la migración, la navegación y la estabilidad en dispositivos Android antiguos.

## [3.9.2 (2370)] - 2026-08-10

### Cambiado:

- Aceleramos considerablemente la firma de migraciones con Keystone.

### Corregido:

- Corregimos problemas de interfaz en las migraciones.

## [3.9.1 (2361)] - 2026-08-08

### Corregido:

- Solucionamos un caso único de migración y un problema de visualización del historial de transacciones.

## [3.9.0 (2339)] - 2026-08-08

### Añadido:

- Añadimos «Mover a Ironwood», una migración guiada que traslada tus fondos de Orchard al nuevo pool protegido Ironwood.
- Añadimos dos formas de migrar: una opción privada que divide tu saldo en transferencias más pequeñas enviadas automáticamente en segundo plano con
  el tiempo, o una transferencia única inmediata.
- Añadimos protección Tor, notificaciones de progreso, compatibilidad con Keystone y un aviso en la pantalla de inicio para seguir tu migración.

## [3.9.0 (2329)] - 2026-08-07

### Añadido:

- Añadimos «Mover a Ironwood», una migración guiada que traslada tus fondos de Orchard al nuevo pool protegido Ironwood.
- Añadimos dos formas de migrar: una opción privada que divide tu saldo en transferencias más pequeñas enviadas automáticamente en segundo plano con
  el tiempo, o una transferencia única inmediata.
- Añadimos protección Tor, notificaciones de progreso, compatibilidad con Keystone y un aviso en la pantalla de inicio para seguir tu migración.

## [3.8.1 (2027)] - 2026-07-30

### Corregido:

- Corregimos varios problemas que afectaban a la visualización del saldo y los detalles de las transacciones. Tus fondos están seguros: esto solo
  corrige cómo la billetera muestra los valores.

## [3.8.1 (2025)] - 2026-07-29

### Corregido:

- Corregimos varios problemas que afectaban a la visualización del saldo y los detalles de las transacciones. Tus fondos están seguros: esto solo
  corrige cómo la billetera muestra los valores.

## [3.8.0 (2023)] - 2026-07-27

### Añadido:

- Agregamos compatibilidad con la actualización de red Ironwood (NU6.3) de Zcash, para mantener tu billetera totalmente compatible con los últimos
  cambios de la red. La función para mover fondos al nuevo pool de Ironwood llegará en una próxima actualización.
- Toca tu saldo en la pantalla de inicio para ver cómo se divide tu ZEC entre los pools de Zcash, incluido el nuevo pool de Ironwood.

## [3.8.0 (2018)] - 2026-07-25

### Añadido:

- Agregamos compatibilidad con la actualización de red Ironwood (NU6.3) de Zcash, para mantener tu billetera totalmente compatible con los últimos
  cambios de la red. La función para mover fondos al nuevo pool de Ironwood llegará en una próxima actualización.

## [3.7.2 (2009)] - 2026-07-11

### Cambiado:

- Refinamos nuestra lista de criptoactivos compatibles con Swap/Pago, centrándonos en los que los usuarios realmente utilizan.

## [3.7.1 (1992)] - 2026-06-29

### Corregido:

- Solucionamos un problema que afectaba a los swaps y pagos de BTC.

## [3.7.0 (1986)] - 2026-06-23

### Añadido:

- Cuando la selección de servidor está en Automático, ahora transmitimos tus transacciones a través de varios servidores para un envío más confiable.
  Puedes cambiarlo en Configuración avanzada.

### Cambiado:

- Realizamos varias mejoras de seguridad y privacidad.

### Corregido:

- Corregimos un problema con la desconexión de una billetera de hardware Keystone.
- Corregimos varios problemas con la visualización del estado de las transacciones.

## [3.6.0 (1914)] - 2026-06-16

### Añadido:

- Hasta ahora los saldos solo se mostraban en USD. Añadimos soporte multimoneda: elige tu moneda en Conversión de Moneda y en el widget de Estado de
  la Billetera.

### Cambiado:

- La nueva selección Automático/Manual mejora la confiabilidad: Automático te mantiene en el mejor servidor. Quienes usan servidor personalizado
  siguen en Manual.
- Las nuevas carteras se sincronizan desde la altura actual de la cadena en vez del checkpoint integrado, omitiendo el escaneo inicial.

## [3.5.3 (1745)] - 2026-06-05

### Cambiado:

- Se eliminaron los servidores desmantelados de la lista de servidores.

## [3.5.2 (1742)] - 2026-06-04

### Cambiado:

- Compatibilidad actualizada con los últimos cambios de la red Zcash. Esta actualización es necesaria para garantizar el correcto funcionamiento de la
  billetera.
- Actualizamos el servidor predeterminado.

## [3.5.1 (1741)] - 2026-06-02

### Cambiado:

- Compatibilidad actualizada con los últimos cambios de la red Zcash. Esta actualización es necesaria para garantizar el correcto funcionamiento de la
  billetera.
- Actualizamos el servidor predeterminado.

## [3.5.0 (1736)] - 2026-05-28

### Añadido:

- Coinholder Polling te permite votar en la gobernanza de Zcash de forma privada, directamente desde tus billeteras Zodl y Keystone.

## [3.4.1 (1698)] - 2026-05-19

### Cambiado:

- Actualizamos el texto del widget de estado de protección.

### Corregido:

- Corregimos un error que impedía proteger cuando había muchas entradas transparentes pequeñas.
- Corregimos que «Enviar de nuevo» no rellenaba correctamente algunos campos.
- Corregimos que el aviso de Conversión de Moneda no aparecía en los flujos de nueva billetera y restauración.

## [3.4.0 (1691)] - 2026-05-12

### Añadido:

- Añadimos altura de cumpleaños al conectar una billetera Keystone.

### Cambiado:

- Actualizamos los textos del flujo de Restauración.

### Corregido:

- Errores de localización con separador decimal de coma.
- Un error que permitía reutilizar una dirección protegida como reembolso de swap.
- Falta de confirmación al copiar una dirección de recepción.
- Tor desactivado tras una alerta de poco espacio, además de otros detalles de UX/UI.

## [3.3.1 (1643)] - 2026-04-10

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.1 (1641)] - 2026-04-10

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.1 (1639)] - 2026-04-09

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.0 (1637)] - 2026-04-08

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.0 (1635)] - 2026-04-08

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.0 (1631)] - 2026-04-07

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.0 (1629)] - 2025-04-07

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.3.0 (1627)] - 2025-04-03

### Añadido:

- Añadimos una función para desconectar una billetera de hardware Keystone.

### Cambiado:

- Actualizamos todas las dependencias.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [3.2.1 (1605)] - 2025-03-28

### Añadido:

- Corregimos la función de Mostrar/Ocultar y la hemos añadido a Swap desde ZEC.
- Añadimos un aviso al widget de estado de la billetera para la protección Tor.

### Cambiado:

- Cambiamos Swap desde ZEC para que utilice FLEX_INPUT y así permitir que se ejecuten los intercambios incompletos.
- Actualizamos y unificamos los elementos y el comportamiento de la interfaz de usuario en ambas plataformas.

### Corregido:

- Solucionamos varios problemas con el manejo de las solicitudes de pago ZIP321.

## [3.2.0 (1600)] - 2025-03-24

### Añadido:

- Corregimos la función de Mostrar/Ocultar y la hemos añadido a Swap desde ZEC.
- Añadimos un aviso al widget de estado de la billetera para la protección Tor.

### Cambiado:

- Cambiamos Swap desde ZEC para que utilice FLEX_INPUT y así permitir que se ejecuten los intercambios incompletos.
- Actualizamos y unificamos los elementos y el comportamiento de la interfaz de usuario en ambas plataformas.

### Corregido:

- Solucionamos varios problemas con el manejo de las solicitudes de pago ZIP321.

## [3.2.0 (1594)] - 2026-03-20

### Añadido:

- Corregimos la función de Mostrar/Ocultar y la hemos añadido a Swap desde ZEC.
- Añadimos un aviso al widget de estado de la billetera para la protección Tor.

### Cambiado:

- Cambiamos Swap desde ZEC para que utilice FLEX_INPUT y así permitir que se ejecuten los intercambios incompletos.
- Actualizamos y unificamos los elementos y el comportamiento de la interfaz de usuario en ambas plataformas.

### Corregido:

- Solucionamos varios problemas con el manejo de las solicitudes de pago ZIP321.

## [3.1.0 (1516)] - 2026-03-06

### Añadido:

- Creamos un mecanismo para contactarnos en caso de problemas con Swap/Pago.
- Añadimos una advertencia de deslizamiento bajo.
- Implementamos la gestión de depósitos incompletos.
- Añadimos más información a los flujos de Swap/Pago.

### Cambiado:

- Actualizamos el deslizamiento predeterminado al 2%.
- Cambiamos el servidor predeterminado.
- Mejoramos UX de la pantalla de depósito.
- Realizamos otras mejoras de UX/UI.

### Corregido:

- Corregimos un error en el árbol de compromiso de notas.

## [3.1.0 (1514)] - 2026-03-06

### Añadido:

- Creamos un mecanismo para contactarnos en caso de problemas con Swap/Pago.
- Añadimos una advertencia de deslizamiento bajo.
- Implementamos la gestión de depósitos incompletos.
- Añadimos más información a los flujos de Swap/Pago.

### Cambiado:

- Actualizamos el deslizamiento predeterminado al 2%.
- Cambiamos el servidor predeterminado.
- Mejoramos UX de la pantalla de depósito.
- Realizamos otras mejoras de UX/UI.

### Corregido:

- Corregimos un error en el árbol de compromiso de notas.

## [3.0.1 (1470)] - 2026-03-02

### Cambiado:

- Actualización de la marca Zashi -> Zodl: cambiamos la marca de Zashi a Zodl, sin afectar la experiencia del usuario.
- Implementamos mejoras en la experiencia de usuario (UX/UI) de Swap/Pago.

### Corregido:

- Corregimos diversos errores y problemas reportados por los usuarios.

## [3.0.1 (1469)] - 2026-02-27

### Cambiado:

- Actualización de la marca Zashi -> Zodl: cambiamos la marca de Zashi a Zodl, sin afectar la experiencia del usuario.
- Implementamos mejoras en la experiencia de usuario (UX/UI) de Swap/Pago.

### Corregido:

- Corregimos diversos errores y problemas reportados por los usuarios.

## [3.0.0 (1468)] - 2026-02-26

### Cambiado:

- Actualización de la marca Zashi -> Zodl: cambiamos la marca de Zashi a Zodl, sin afectar la experiencia del usuario.
- Implementamos mejoras en la experiencia de usuario (UX/UI) de Swap/Pago.

### Corregido:

- Corregimos diversos errores y problemas reportados por los usuarios.

## [3.0.0 (1467)] - 2026-02-25

### Cambiado:

- Actualización de la marca Zashi -> Zodl: cambiamos la marca de Zashi a Zodl, sin afectar la experiencia del usuario.
- Implementamos mejoras en la experiencia de usuario (UX/UI) de Swap/Pago.

### Corregido:

- Corregimos diversos errores y problemas reportados por los usuarios.

## [3.0.0 (1466)] - 2026-02-25

### Cambiado:

- Actualización de la marca Zashi -> Zodl: cambiamos la marca de Zashi a Zodl, sin afectar la experiencia del usuario.
- Implementamos mejoras en la experiencia de usuario (UX/UI) de Swap/Pago.

### Corregido:

- Corregimos diversos errores y problemas reportados por los usuarios.

## [2.4.11 (1426)] - 2026-01-28

### Añadido:

- Actualizamos los íconos para de Swap/Pay.

### Cambiado:

- Introdujimos nuevo estado Pendiente para los flujos de transacciones, que reemplazó nuestros estados de Error.
- Actualizamos los íconos y las copias.
- Mejoramos la gestión de errores.
- Movimos la Conversión de Moneda de la Configuración Avanzada a Más opciones.

### Corregido:

- Mejoramos la UI/UX de gestión de errores.
- Mejoramos la experiencia de descarga de parámetros de Sapling.
- Corregimos varios problemas y fallos reportados.

## [2.4.11 (1424)] - 2026-01-21

### Añadido:

- Actualizamos los íconos para de Swap/Pay.

### Cambiado:

- Introdujimos nuevo estado Pendiente para los flujos de transacciones, que reemplazó nuestros estados de Error.
- Actualizamos los íconos y las copias.
- Mejoramos la gestión de errores.
- Movimos la Conversión de Moneda de la Configuración Avanzada a Más opciones.

### Corregido:

- Mejoramos la UI/UX de gestión de errores.
- Mejoramos la experiencia de descarga de parámetros de Sapling.
- Corregimos varios problemas y fallos reportados.

## [2.4.11 (1419)] - 2025-12-18

### Añadido:

- Actualizamos los íconos para de Swap/Pay.

### Cambiado:

- Introdujimos nuevo estado Pendiente para los flujos de transacciones, que reemplazó nuestros estados de Error.
- Actualizamos los íconos y las copias.
- Mejoramos la gestión de errores.
- Movimos la Conversión de Moneda de la Configuración Avanzada a Más opciones.

### Corregido:

- Mejoramos la UI/UX de gestión de errores.
- Mejoramos la experiencia de descarga de parámetros de Sapling.
- Corregimos varios problemas y fallos reportados.

## [2.4.11 (1418)] - 2025-12-18

### Añadido:

- Actualizamos los íconos para de Swap/Pay.

### Cambiado:

- Introdujimos nuevo estado Pendiente para los flujos de transacciones, que reemplazó nuestros estados de Error.
- Actualizamos los íconos y las copias.
- Mejoramos la gestión de errores.
- Movimos la Conversión de Moneda de la Configuración Avanzada a Más opciones.

### Corregido:

- Mejoramos la UI/UX de gestión de errores.
- Mejoramos la experiencia de descarga de parámetros de Sapling.
- Corregimos varios problemas y fallos reportados.

## [2.4.10 (1413)] - 2025-12-16

### Añadido:

- Actualizamos los íconos para de Swap/Pay.

### Cambiado:

- Introdujimos nuevo estado Pendiente para los flujos de transacciones, que reemplazó nuestros estados de Error.
- Actualizamos los íconos y las copias.
- Mejoramos la gestión de errores.
- Movimos la Conversión de Moneda de la Configuración Avanzada a Más opciones.

### Corregido:

- Mejoramos la UI/UX de gestión de errores.
- Mejoramos la experiencia de descarga de parámetros de Sapling.
- Corregimos varios problemas y fallos reportados.

## [2.4.10 (1412)] - 2025-12-16

### Añadido:

- Actualizamos los íconos para de Swap/Pay.

### Cambiado:

- Introdujimos nuevo estado Pendiente para los flujos de transacciones, que reemplazó nuestros estados de Error.
- Actualizamos los íconos y las copias.
- Mejoramos la gestión de errores.
- Movimos la Conversión de Moneda de la Configuración Avanzada a Más opciones.

### Corregido:

- Mejoramos la UI/UX de gestión de errores.
- Mejoramos la experiencia de descarga de parámetros de Sapling.
- Corregimos varios problemas y fallos reportados.

## [2.4.9 (1387)] - 2025-12-09

### Añadido:

- Mejoramos el manejo de errores, facilitando su comprensión y resolución.
- Añadimos una opción para activar la protección de Tor en el proceso de Restauración.

### Cambiado:

- Añadimos un botón de swap.
- Mejoramos el rendimiento de Conversión de Moneda.
- Movimos la función Pagar con Flexa a Más opciones.
- Eliminamos la integración de Coinbase Onramp.
- Mejoramos la experiencia de Restablecer Zashi.

### Corregido:

- Solucionamos problemas reportados por los usuarios.
- Implementamos una función para recuperar los datos de las transacciones.

## [2.4.9 (1386)] - 2025-12-04

### Añadido:

- Mejoramos el manejo de errores, facilitando su comprensión y resolución.
- Añadimos una opción para activar la protección de Tor en el proceso de Restauración.

### Cambiado:

- Añadimos un botón de swap.
- Mejoramos el rendimiento de Conversión de Moneda.
- Movimos la función Pagar con Flexa a Más opciones.
- Eliminamos la integración de Coinbase Onramp.
- Mejoramos la experiencia de Restablecer Zashi.

### Corregido:

- Solucionamos problemas reportados por los usuarios.
- Implementamos una función para recuperar los datos de las transacciones.

## [2.4.8 (1321)] - 2025-11-20

### Cambiado:

- Actualizamos las funciones de Intercambio y Pago para usar direcciones protegidas en lugar de transparentes. ¡Privacidad activada!

### Corregido:

- También corregimos algunos errores reportados por los usuarios.

## [2.4.8 (1319)] - 2025-11-14

### Cambiado:

- Actualizamos las funciones de Intercambio y Pago para usar direcciones protegidas en lugar de transparentes. ¡Privacidad activada!

### Corregido:

- También corregimos algunos errores reportados por los usuarios.

## [2.4.7 (1309)] - 2025-11-05

### Añadido:

- Añadimos retroalimentación háptica para acciones importantes del usuario.

### Cambiado:

- Añadimos un nuevo servidor a la lista de servidores de Zashi.
- Aumentamos el plazo para realizar intercambios y evitar reembolsos anticipados.

### Corregido:

- Realizamos numerosas correcciones de errores, refactorización y mejoras en la experiencia de usuario (UX/UI).
- Implementamos un mecanismo para detectar fondos de transacciones TEX fallidas.

## [2.4.6 (1279)] - 2025-10-27

### Fixed:

- Solucionamos un problema que generaba un error al intercambiar cantidades mayores. ¡A intercambiar!

## [2.4.5 (1276)] - 2025-10-24

### Corregido:

- Corregimos un problema de saldo y protección que afectaba las billeteras de algunos usuarios.

## [2.4.5 (1274)] - 2025-10-23

### Corregido:

- Corregimos un problema de saldo y protección que afectaba las billeteras de algunos usuarios.

## [2.4.4 (1265)] - 2025-10-20

### Cambiado:

- Implementamos la actualización automática de los estados de intercambio/pago.
- Eliminamos el logotipo de Keystone del código QR; nadie tiene por qué saber que tienes uno.
- Abordamos el requisito de tamaño de la biblioteca de Google.

### Corregido:

- Solucionamos un problema con una transacción entrante pendiente permanente.
- Solucionamos un error de falso positivo en un envío de TEX.
- Solucionamos un problema por el cual la aplicación se bloqueaba durante la estimación de la altura del bloque.
- También corregimos algunos errores adicionales.

## [2.4.3 (1250)] - 2025-10-13

### Corregido:

- Corrección de errores
- Actualizaciones de UI/UX

## [2.4.2 (1248)] - 2025-10-07

### Cambiado:

- Eliminamos los servidores lwd de la lista de servidores porque pronto dejarán de recibir soporte.

### Corregido:

- Solucionamos algunos problemas de interfaz de usuario.

## [2.4.1 (1240)] - 2025-10-03

### Añadido:

- ¡La función de swap hacia ZEC que estaban esperando! Con el apoyo de Near Intents.
- Usa Zashi para intercambiar cualquier criptomoneda compatible hacia Zcash.
- Deposita fondos con cualquiera de tus billeteras favoritas.
- Recibe ZEC en Zashi y protégelos.
- Consulta las transacciones entrantes más rápido con la detección de mempool.
- Confirma tu cambio más rápido con 3 confirmaciones
- Más correcciones de errores y actualizaciones de diseño

## [2.4.1 (1239)] - 2025-10-02

### Añadido:

- ¡La función de swap hacia ZEC que estaban esperando! Con el apoyo de Near Intents.
- Usa Zashi para intercambiar cualquier criptomoneda compatible hacia Zcash.
- Deposita fondos con cualquiera de tus billeteras favoritas.
- Recibe ZEC en Zashi y protégelos.
- Consulta las transacciones entrantes más rápido con la detección de mempool.
- Confirma tu cambio más rápido con 3 confirmaciones
- Más correcciones de errores y actualizaciones de diseño

## [2.4.0 (1225)] - 2025-09-30

### Añadido:

- ¡La función de swap hacia ZEC que estaban esperando! Con el apoyo de Near Intents.
- Usa Zashi para intercambiar cualquier criptomoneda compatible hacia Zcash.
- Deposita fondos con cualquiera de tus billeteras favoritas.
- Recibe ZEC en Zashi y protégelos.
- Consulta las transacciones entrantes más rápido con la detección de mempool.
- Confirma tu cambio más rápido con 3 confirmaciones

## [2.4.0 (1223)] - 2025-09-30

### Añadido:

- ¡La función de swap hacia ZEC que estaban esperando! Con el apoyo de Near Intents.
- Usa Zashi para intercambiar cualquier criptomoneda compatible hacia Zcash.
- Deposita fondos con cualquiera de tus billeteras favoritas.
- Recibe ZEC en Zashi y protégelos.
- Consulta las transacciones entrantes más rápido con la detección de mempool.
- Confirma tu cambio más rápido con 3 confirmaciones

## [2.3.0 (1160)] - 2025-09-15

### Añadido:

- CrossPay con Near Intents
- Utiliza ZEC protegido para realizar pagos entre cadenas con Zashi y Near Intents.
- Accesible a través del nuevo botón Pagar en la pantalla de inicio.

## [2.3.0 (1159)] - 2025-09-15

### Añadido:

- CrossPay con Near Intents
- Utiliza ZEC protegido para realizar pagos entre cadenas con Zashi y Near Intents.
- Accesible a través del nuevo botón Pagar en la pantalla de inicio.

## [2.2.1 (1121)] - 2025-08-29

### Añadido:

- Swap ZEC con Zashi:
- Swap ZEC protegidos por cualquier criptomoneda compatible con la integración de Near Intents.
- Zashi es una billetera exclusiva para ZEC, por lo que necesitarás una dirección de billetera válida para el activo al que vas a intercambiar.

## [2.2.0 (1120)] - 2025-08-27

### Añadido:

- Swap ZEC con Zashi:
- Swap ZEC protegidos por cualquier criptomoneda compatible con la integración de Near Intents.
- Zashi es una billetera exclusiva para ZEC, por lo que necesitarás una dirección de billetera válida para el activo al que vas a intercambiar.

## [2.1.0 (999)] - 2025-08-06

### Añadido:

- El cliente Tor de Zashi ahora puede utilizarse para:
- Enviar transacciones ZEC
- Obtener datos de transacciones
- Conectarse a APIs de terceros (ej. NEAR, pronto!)
- Obtener tasas de cambio ZEC-USD
- Si Tor está disponible en tu región, te recomendamos activarlo en la Configuración Avanzada.

### Cambiado:

- Agregamos explicadores de direcciones.
- Mejoramos el tiempo de inicio de la app.
- Corregimos errores en el escaneo ZIP 321, el flujo de reenviar y otros problemas de UI/UX.

## [2.1.0 (997)] - 2025-07-30

### Añadido:

- El cliente Tor de Zashi ahora puede utilizarse para:
- Enviar transacciones ZEC
- Obtener datos de transacciones
- Conectarse a APIs de terceros (ej. NEAR)
- Obtener tasas de cambio ZEC-USD
- Si Tor está disponible en tu región, te recomendamos activarlo.
- La conversión de moneda ahora solo funciona con Tor habilitado.

### Cambiado:

- Agregamos explicadores de direcciones.
- Mejoramos el tiempo de inicio de la app.
- Corregimos errores en el escaneo ZIP 321, el flujo de reenviar y otros problemas de UI/UX.

## [2.1.0 (996)] - 2025-07-29

### Añadido:

- El cliente Tor de Zashi ahora puede utilizarse para:
- Enviar transacciones ZEC
- Obtener datos de transacciones
- Conectarse a APIs de terceros (ej. NEAR)
- Obtener tasas de cambio ZEC-USD
- Si Tor está disponible en tu región, te recomendamos activarlo.
- La conversión de moneda ahora solo funciona con Tor habilitado.

### Cambiado:

- Agregamos explicadores de direcciones.
- Mejoramos el tiempo de inicio de la app.
- Corregimos errores en el escaneo ZIP 321, el flujo de reenviar y otros problemas de UI/UX.

## [2.0.5 (974)] - 2025-06-25

### Corregido:

- Hemos solucionado un fallo que ocurría cuando fallaba la inicialización de Tor.

## [2.0.4 (973)] - 2025-06-16

### Añadido:

- Agregamos un trigger para obtener una nueva tasa de conversión cuando navega a la pantalla Enviar.

### Cambiado:

- Unificamos el comportamiento de los separadores de grupos y decimales para evitar gastos excesivos.
- Actualizamos los iconos Enviar y Recibir.
- Actualizamos la copia en la pantalla Recibir.
- Actualizamos la animación en la pantalla Enviar.

### Corregido:

- Solucionamos el problema con la obtención del tipo de cambio de USD y lo hicimos más fiable.

## [2.0.3 (965)] - 2025-05-19

### Cambiado:

- Zashi ya no incluye receptores transparentes en las Direcciones Unificadas.
- La pantalla Recibir ahora muestra una DU rotativa y solo protegida, que se genera cada vez que se abre la pantalla Recibir.
- Todas las transacciones enviadas a tus diferentes Direcciones Unificadas rotativas se mantendrán como parte del saldo de una billetera con la misma
  frase de recuperación.
- Las billeteras y plataformas de intercambio que no admitan el envío de fondos a receptores protegidos requerirán una dirección transparente.

## [2.0.2 (962)] - 2025-05-14

### Cambiado:

- Al ingresar un monto en USD, redondeamos automáticamente a los 5000 Zatoshi más cercanos evitando el acarreo de cantidades no gastables en tu
  billetera.
- Actualizamos la posición de los botones principal y secundario.
- Actualizamos el diseño de la pantalla Recibir.
- Actualizamos los íconos de las pantallas Enviar y Recibir.
- Mejoramos el texto en algunos puntos.
- Ajustes adicionales a la interfaz de usuario.

### Corregido:

- Hicimos algunas correcciones de errores.

## [2.0.1 (941)] - 2025-04-29

### Añadido:

- Un widget de estado de la billetera te ayuda a navegar por Zashi y a obtener información con un click.

### Cambiado:

- Pantalla de inicio rediseñada y navegación optimizada.
- Saldos rediseñados con un nuevo componente Gastable en la pantalla de envío.
- Flujo de restauración renovado.
- ¡Crea tu billetera facil! Un nuevo proceso de backup que se traslado a cuando recibes los primeros fondos.
- Firebase Crashlytics es totalmente opcional.
- ¡Escanear un código QR ZIP 321 abre Zashi!

## [2.0.0 (934)] - 2025-04-25

### Añadido:

- Un widget de estado de la billetera te ayuda a navegar por Zashi y a obtener información con un click.

### Cambiado:

- Pantalla de inicio rediseñada y navegación optimizada.
- Saldos rediseñados con un nuevo componente Gastable en la pantalla de envío.
- Flujo de restauración renovado.
- ¡Crea tu billetera facil! Un nuevo proceso de backup que se traslado a cuando recibes los primeros fondos.
- Firebase Crashlytics es totalmente opcional.
- ¡Escanear un código QR ZIP 321 abre Zashi!

## [1.5.2 (932)] - 2025-04-23

### Añadido:

- Hemos añadido una opción para que los usuarios de Playstore no compartan informes de fallos a través de Firebase Crashlytics. Puedes encontrar esta
  nueva configuración en Configuración Avanzada -> Informes de fallos.

## [1.5.2 (929)] - 2025-04-09

### Corregido

- ¡Corrección de errores 1.5!
- Solucionamos un problema de migración que afectaba a algunos usuarios de la versión 1.5 de la app.
- También eliminamos la pantalla de Advertencia de Seguridad redundante que informaba incorrectamente al usuario
  sobre informes de fallas no incluidos en la versión Zashi Android FOSS.

## [1.5.2 (926)] - 2025-04-03

### Corregido:

- ¡Corrección de errores 1.5!
- Solucionamos un problema de migración que afectaba a algunos usuarios de la versión 1.5 de la app.

## [1.5.1 (925)] - 2025-03-31

### Añadido:

- Zashi ahora puede ayudarte a recuperar fondos desde billeteras completamente transparentes como Ledger. Recomendamos importar la frase de
  recuperación de tu billetera hardware transparente en una billetera Keystone y luego emparejarla con Zashi usando la integración con Keystone.

### Corregido:

- Solucionamos un problema de larga data con el árbol de compromisos de notas que afectaba a un pequeño número de usuarios. Ahora Zashi permite gastar
  fondos que estaban atascados.

## [1.5 (923)] - 2025-03-27

### Añadido:

- Zashi ahora puede ayudarte a recuperar fondos desde billeteras completamente transparentes como Ledger. Recomendamos importar la frase de
  recuperación de tu billetera hardware transparente en una billetera Keystone y luego emparejarla con Zashi usando la integración con Keystone.

### Corregido:

- Solucionamos un problema de larga data con el árbol de compromisos de notas que afectaba a un pequeño número de usuarios. Ahora Zashi permite gastar
  fondos que estaban atascados.

## [1.4 (876)] - 2025-03-04

### Añadido

- Nueva funcionalidad ”Exporta Archivo de Impuestos”.
- Transacciones Favoritas y notas personalizadas.
- Filtros para transacciones.
- Descarga Zashi desde F-Droid y GitHub.

### Cambiado

- Rediseño total del Historial de Transacciones.
- Accede a KeyStone desde la pantalla de integraciones.
- Mejoramos la experiencia de firmado de transacciones.

### Corregido

- No más fallos al enviar en KeyStone, han sido arreglados.
- ”Exporta Archivo de Impuestos” también está corregido.

## [1.4 (873)] - 2025-03-03

### Añadido

- Nueva funcionalidad “Exporta Archivo de Impuestos”.
- Transacciones Favoritas y notas personalizadas.
- Filtros para transacciones recibidas, enviadas, favoritas y personalizadas.
- Descarga Zashi Android desde F-Droid y GitHub.

### Cambiado

- Rediseño total del Historial de Transacciones.
- Accede a KeyStone desde la pantalla de integraciones.
- Mejoramos la experiencia de firmado de transacciones.

### Corregido

- No más problemas con el envío de KeyStone, lo arreglamos!

## [1.3.3 (839)] - 2025-01-23

### Cambiado

- Refactorizamos la lógica de la imagen del código QR para que funcione con el nuevo componente ZashiQr.
- Ahora, los colores de la imagen del código QR en la pantalla de SignTransaction son los mismos en ambos temas de
  color, mejorando el escaneo por parte del dispositivo Keystone.
- Mejoramos la lógica del progreso de sincronización de bloques para devolver un porcentaje incompleto en caso de que
  el sincronizador aún esté en el estado SYNCING.
- Actualizamos el SDK de Keystone a la versión 0.7.10, lo que incluye una mejora significativa en el escaneo de
  códigos QR.

### Corregido

- Corregimos la lógica del popup de Desconectado en los casos en que la aplicación pasa a segundo plano.
- También resolvimos un problema con la pila de navegación de la aplicación, que no se limpiaba correctamente después
  de hacer clic en el botón Ver Transacciones.

## [1.3.2 (829)] - 2025-01-10

### Cambiado

- Zashi ahora muestra la versión oscura de los códigos QR en el tema oscuro.
- Mejoramos el escáner de códigos QR para que sea más rápido.
- Reestructuramos las pantallas de Enviar para optimizar su funcionamiento.

### Corregido

- Solucionamos la manera en que Zashi procesa las direcciones contenidas en los códigos QR.

## [1.3.1 (822)] - 2025-01-07

### Corregido

- Hemos corregido un bug en Coinbase Onramp que había impactando a nuestros usuarios cuando hacen compras con sus
  cuentas de Coinbase. Ahora pasamos la dirección pública correcta a Coinbase y tus ZEC son enviados directamente a
  tu Billetera Zashi en lugar de tu cuenta de Coinbase.

## [1.3 (812)] - 2024-12-19

### Añadido

La integración de Zashi con la Billetera Física Keystone esta ya disponible!

- Conecta to Billetera Fisica Keystone con Zashi.
- Firma tus transacciones con tu Billetera Keystone.
- Incluye soporte para ambos ZEC transparentes y protegidos.

## [1.2.3 (799)] - 2024-11-26

### Añadido

- ¡Finalmente está aquí! ¡La integración de Flexa a tu servicio!
- Paga con Flexa en comercios compatibles en Estados Unidos, Canadá y El Salvador.
- Te está esperando en la configuración de Zashi.

## [1.2.2 (789)] - 2024-11-18

### Añadido

- ¡Hola!, Zashi aprendió Español.
- Nuevo manejo de transacciones de baja denominación, esto hace transacciones más rápidas y uso eficiente del saldo.
- Implementación de encriptado y almacenamiento remoto de información en agenda.
- Se agrego una barra de progreso y nuevas pantallas de éxito y falla.
- Inicio de aplicación con autenticación implementada.

### Cambiado

- Mejora en pantalla de configuración y estatus.
- Comentarios y sugerencias mejoradas.

### Corregido

- Icono de transacciones privadas arreglado.
