## Antes de empezar

OpenSMS reemplaza la app de mensajes de tu teléfono. Necesitas Android 10 o posterior, y una SIM que pueda enviar SMS.

Antes de cambiar, ten en cuenta sus límites:

- **No hay chats RCS.** Android no los ofrece a otras apps. Son los que muestran cuándo la otra persona está escribiendo.
- **No hay fotos ni mensajes de grupo.** Son MMS, y se pierden mientras OpenSMS es la app predeterminada. Si los necesitas, sigue con tu app actual.
- **No sirve para emergencias.** Un mensaje puede llegar tarde o no llegar. Llama al número de emergencias de tu país.

Hay otro proyecto de código abierto con el mismo nombre, que también envía SMS desde otros sistemas. No tiene relación con este. Este es el OpenSMS de Grupo EFE, S.A., y su web es `opensms.app`.

## Instalarla y usarla como app de mensajes

1. Si usas los chats RCS, desactívalos en tu app actual. En Mensajes de Google, toca tu foto y abre **Ajustes de Mensajes > Chats RCS**. Si no lo haces, otras personas pueden seguir escribiéndote por ahí, y no lo verás.
2. Instala OpenSMS y ábrela.
3. Toca **Usar como predeterminada** y elige OpenSMS. Si Android no te pregunta, toca **Abrir ajustes** y elígela como app de SMS.
4. Activa las notificaciones cuando la app te lo ofrezca. Sin ellas, los mensajes llegan, pero OpenSMS no puede avisarte.
5. Si ves números en lugar de los nombres de tus contactos, abre **Ajustes > Nombres de contactos** y permite el acceso. Es opcional: ahí también puedes quitarlo.

Los SMS que ya tenías aparecen solos, porque los guarda Android y no cada app.

**Para volver a otra app,** elígela en los ajustes de Android, en las apps predeterminadas. Tus SMS se quedan en el teléfono. La API de OpenSMS se detiene, y los mensajes que estaban en espera no se envían.

## Leer y escribir mensajes

- **Escribir.** Toca el botón **+** y escribe un nombre o un número. Para responder, abre la conversación.
- **Escribir a varias personas.** Añádelas todas en **Para**. Cada una recibe un mensaje aparte y no ve a las demás. La pantalla te dice cuántos SMS usa en total.
- **Elegir la SIM.** Con dos SIM, elige la que envía cada mensaje, junto al texto o en **De**.
- **Responder desde la notificación.** Toca **Responder** o **Marcar como leído**. Si el teléfono está bloqueado, te pide desbloquearlo antes de enviar.
- **Buscar.** Toca **Buscar mensajes** y escribe una palabra, un nombre o un número.
- **Copiar o eliminar.** Toca un mensaje para ver sus opciones. Para eliminar una conversación, mantenla pulsada en la lista. No se puede deshacer.

Un texto largo usa varios SMS, y también uno con emojis o algunas tildes. Antes de enviarlo, la app te muestra cuántos son, porque la operadora cobra cada uno.

## Si un mensaje no se envió

Debajo de cada mensaje puedes ver qué pasó:

| Qué dice | Qué significa |
|---|---|
| **Esperando para enviarse** o **Enviando** | El teléfono todavía no ha terminado. |
| **Enviado** | La red lo aceptó. Algunas operadoras no dicen si se entregó. |
| **Entregado** | Lo tiene el otro teléfono. |
| **Todavía no se envió. Se volverá a intentar.** | Hubo un problema que puede pasar, como la señal. No tienes que hacer nada. |
| **No se envió**, con un motivo | OpenSMS no lo intentará más. Resuelve el motivo y toca **Enviar otra vez**. |
| **No se pudo confirmar si se envió** | Puede que haya llegado. Si lo envías otra vez, la otra persona podría recibirlo dos veces. |

Si no hay un motivo claro, revisa primero el saldo de tu SIM.

## Usar la API

La API permite que tus propios sistemas envíen SMS por este teléfono: una tienda, un servidor o un script. Está desactivada hasta que tú la actives. Si solo quieres una app para tus mensajes, puedes saltarte el resto de esta guía.

> **La API no cifra lo que envía.** Otra persona en la misma red podría leer los mensajes y la clave de API, y usarla para enviar SMS a tu costa. Úsala solo en una red de confianza, como la de tu casa o tu negocio, y nunca en una pública. Desde otro lugar, usa una VPN, que cifra la conexión.

1. Conecta el teléfono y tu sistema a la misma red.
2. Abre **Ajustes** y activa **Usar la API**.
3. Copia la clave de API y guárdala en un lugar seguro. El teléfono la muestra una sola vez.
4. Abre la pestaña **API**. Tiene la dirección para tus sistemas, como `http://192.168.1.20:8080`.
5. En la misma pestaña, toca **Cómo usarla**. Tiene ejemplos con la dirección de tu teléfono, listos para copiar.

Reserva esa dirección para el teléfono en tu router, para que no cambie. Si tus sistemas se conectan por una VPN del teléfono, activa **Ajustes > Conexión > Permitir conexiones por VPN**.

Mientras la API está activada, Android muestra una notificación. Desde ahí también puedes desactivarla.

Quien programe tu sistema necesita la [guía de la API](https://github.com/Open-Layer/OpenSMS/blob/main/docs/api-guide.md) (en inglés), con todas las funciones. Por ejemplo, puede programar mensajes para otra fecha.

## Decidir qué pueden hacer tus sistemas

En **Ajustes > Claves y permisos**:

- **Crea una clave para cada sistema.** Si una se filtra, o si dejas de usar un sistema, cambias solo esa. **Reemplazar** te da una clave nueva, y **Revocar** la quita. La anterior deja de funcionar en el momento.
- **Leer todos tus SMS** está desactivado, así que los sistemas solo ven los mensajes que se enviaron por la API. Si lo activas, cualquier sistema con una clave puede leer tus conversaciones privadas y los códigos de tu banco.
- **Enviar a números cortos y especiales** está desactivado, porque pueden costar mucho más. La API nunca envía a números de emergencia.
- **Registro de seguridad** muestra qué cambió, y qué direcciones se bloquearon por usar claves incorrectas.

## Evitar que el teléfono detenga la API

Muchos teléfonos detienen las apps que no estás usando. Abre **Ajustes > Conexión > Ahorro de batería**: la app dice qué cambiar en tu teléfono y abre los ajustes de Android.

| Teléfono | Qué cambiar |
|---|---|
| Xiaomi, Redmi, POCO | En los ajustes de OpenSMS, activa el **inicio automático** y elige **Sin restricciones** en el ahorro de batería. |
| Samsung | En los ajustes de batería, añade OpenSMS a las apps que nunca se suspenden. |
| Huawei, Honor | En los ajustes de batería, abre **Inicio de aplicaciones**, gestiona OpenSMS manualmente y permite que se inicie y funcione en segundo plano. |
| Oppo, realme, OnePlus, vivo | En los ajustes de batería de OpenSMS, permite que se inicie sola y que funcione en segundo plano. |
| Otros | En los ajustes de batería, elige no optimizar OpenSMS. |

Los nombres pueden cambiar con cada versión de Android.

Si usas el teléfono solo para la API, activa también **Iniciar al encender el teléfono**, en **Ajustes > Conexión**, y déjalo enchufado. Sin esa opción, la API sigue desactivada después de un reinicio, hasta que tú la actives.

## Elegir cómo envía la API

En **Ajustes > SIM y envíos**:

| Opción | Qué hace | Valor inicial |
|---|---|---|
| **SIM que usa la API** | Con dos SIM, se turnan. Desactiva la que quieras solo para ti. | Todas |
| **Pausa en los envíos masivos** | El tiempo entre un mensaje y el siguiente, cuando una solicitud es para varias personas. Un texto largo espera más. | 10 segundos |
| **Intentos por mensaje** | Cuántas veces lo intenta el teléfono, si el problema puede pasar. | 5 |
| **Espera por una SIM** | Cuánto espera un mensaje si ninguna SIM puede enviar. Después, falla. | 24 horas |

Si fallan 3 mensajes seguidos con una SIM, OpenSMS deja de usarla para la API y te avisa. Puede ser el saldo: revísalo, y toca **Volver a usarla**.

## Ver qué enviaron tus sistemas

La pestaña **API** muestra cuántos mensajes hay en espera, enviados o con errores. Toca un número para verlos. Debajo, en **Actividad**:

- **Operaciones** tiene cada solicitud, con su avance. Abre una para cancelar lo que no se envió.
- **Mensajes** tiene cada persona, con el resultado y los intentos. Abre uno que falló para enviarlo de nuevo.
- **Eventos y errores** tiene cada cambio, del más nuevo al más antiguo.

OpenSMS borra esta actividad después de 30 días. Puedes cambiarlo en **Ajustes > Conservar la actividad**. Tus conversaciones no se borran.

## Conectarla con otros sistemas

- **Avisos a tus sistemas.** En **Ajustes > Avisos a tus sistemas**, añade la dirección de un sistema, y el teléfono le dice qué pasa con cada mensaje que envía la API. Nunca envía el texto. La [guía de la API](https://github.com/Open-Layer/OpenSMS/blob/main/docs/api-guide.md#receive-events) (en inglés) explica cómo recibirlos.
- **Enviar desde internet, sin una VPN.** Con un proyecto gratuito de Firebase que es tuyo, tus sistemas pueden enviar desde cualquier lugar. Google puede leer los números, los textos y la clave de API de esas solicitudes. La [guía de Firebase](https://github.com/Open-Layer/OpenSMS/blob/main/docs/firebase-guide.md) (en inglés) tiene los pasos.

## Lo que depende de ti

- **El costo.** Tu operadora cobra cada SMS, también los de tus sistemas. OpenSMS no tiene ningún límite, así que un error en tu sistema puede gastar todo tu saldo.
- **Las reglas de tu operadora.** Muchos planes personales no permiten los envíos automáticos, y la operadora puede bloquear la línea. Pregunta antes de enviar a muchas personas.
- **El permiso de las personas.** Escribe solo a quienes aceptaron recibir tus mensajes, y deja de hacerlo si te lo piden. Las leyes de tu país pueden exigir más.
- **Las claves.** Cualquiera que tenga una puede enviar SMS a tu costa. Nunca la compartas en un mensaje, una imagen o un repositorio público.

Los [términos y condiciones](/es/terms/) tienen los detalles, y la [política de privacidad](/es/privacy/) dice qué datos usa la app.

## Más ayuda

[Soporte](/es/support/) tiene los problemas más comunes y cómo escribirnos.
