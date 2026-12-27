OpenSMS no tiene cuentas, anuncios ni analítica, y el proyecto no tiene ningún servidor que reciba tus datos. Grupo EFE, S.A. nunca ve tus mensajes, tus contactos ni tu número de teléfono.

Tus datos salen del teléfono solo cuando envías un mensaje, o cuando decides conectar tus propios sistemas.

Desde la versión 1.1, OpenSMS también tiene MMS, grupos, números bloqueados, un archivo de diagnóstico, y webhooks para los mensajes que llegan. La versión 1.0 no los tiene.

## Qué usa OpenSMS

| Datos | Para qué |
|---|---|
| Tus mensajes: SMS y MMS, con sus fotos y otros archivos | Para recibirlos, mostrarlos, buscarlos y enviarlos, porque OpenSMS es tu app de mensajes. |
| Tus contactos | Para mostrar nombres en lugar de números, y elegir a quién escribir. Es opcional. |
| Las tarjetas SIM: su nombre, operadora, número y estado | Para elegir cuál envía cada mensaje, y saber si puede enviar. |
| Las notificaciones | Para avisarte que llegó un mensaje, que la API está activada o que dejó de usar una SIM. Es opcional. |
| Los números que bloqueas | Para que no lleguen sus mensajes ni sus llamadas. Es la lista de Android. |
| La red | Para los MMS, que pasan por tu operadora. También para la API, sus webhooks y Firebase, si los activas. |

OpenSMS no usa tu ubicación, tu cámara ni tu micrófono. Solo abre los archivos que tú eliges: los que envías en un mensaje, y el de Firebase. Antes de enviar una foto, le quita el lugar y los otros datos que escribió la cámara.

## Qué se queda en el teléfono

| Datos | Por cuánto tiempo |
|---|---|
| Tus mensajes, en el almacén de mensajes de Android | Hasta que los elimines. Siguen ahí si cambias de app o desinstalas OpenSMS. |
| Lo que tus sistemas enviaron por la API: los números, el texto, el resultado y la dirección de cada sistema | 30 días. Puedes elegir de 1 a 365. |
| Los archivos de un MMS que tus sistemas enviaron por la API | Hasta que el teléfono lo envíe. Después están en el mensaje. |
| El resultado de los mensajes que escribes en el teléfono, sin el número ni el texto | Lo mismo. |
| El registro de seguridad: cambios en la API y sus claves, y direcciones bloqueadas | Lo mismo. |
| El registro de los avisos que recibieron tus sistemas, sin números ni textos | 7 días, o menos si eliges un plazo más corto. |
| Lo que configuraste: las claves de API, los webhooks y el proyecto de Firebase | Hasta que lo elimines. OpenSMS conserva el registro de una clave revocada el mismo tiempo que la actividad. |
| Los números que bloqueas, en la lista de Android | Hasta que los desbloquees. Siguen ahí si cambias de app o desinstalas OpenSMS. |
| La última tarjeta SIM de cada ranura: su nombre, operadora, número y estado | Hasta que desinstales OpenSMS. |

Lo que todavía no ha terminado se queda hasta que termine. Si eliminas un mensaje, OpenSMS también borra su número de los datos de la API. Una solicitud puede tener muchos mensajes con el mismo texto, así que OpenSMS borra el texto cuando los eliminas todos.

OpenSMS guarda estos datos en su almacenamiento privado, que Android cifra. No guarda las claves de API: solo un hash, sus últimos 4 caracteres, su nombre, y cuándo se crearon y se usaron por última vez. Cifra los secretos de los webhooks con una clave que Android protege. Las copias de seguridad de Android no incluyen nada de esto. Al desinstalar la app, se borra.

Otras apps a las que permitas leer tus SMS también pueden leer los mensajes del almacén de Android.

## Cuándo salen tus datos del teléfono

**Cuando envías un mensaje.** Tu operadora y la de la otra persona reciben el número, el texto y los archivos. En un grupo, cada persona ve los números de las demás. Los SMS y los MMS no tienen cifrado de extremo a extremo.

**Si activas la API.** Está desactivada por defecto. Los sistemas que tienen una clave pueden enviar mensajes, leer los que se enviaron por la API, y ver el nombre, la operadora y el estado de las SIM, pero no su número. Pueden leer todos los mensajes del teléfono, con sus fotos y otros archivos, solo si además lo permites, con otra opción.

La API funciona en tu red local y no cifra lo que envía. Otra persona en la misma red podría leerlo. Úsala solo en una red de confianza, o por una VPN.

**Si activas Firebase.** Está desactivado por defecto. Tus sistemas pueden enviar las solicitudes por internet, con un proyecto de Firebase que es tuyo. Google las lleva hasta el teléfono y puede leer los números, los textos y la clave de API. También recibe un identificador de esta instalación de la app. Al desactivarlo, el teléfono deja de recibirlas, pero ese identificador puede quedarse en tu proyecto.

**Si añades un webhook.** OpenSMS envía a esa dirección el número de teléfono y el estado de los mensajes de la API, y la referencia que escribió tu sistema, sin el texto.

**Si además activas «Mensajes que llegan» en un webhook.** Está desactivado por defecto, y el teléfono te pregunta antes. OpenSMS envía a esa dirección cada SMS y MMS que llega mientras la API está activada: el número de quien escribe, el texto, la fecha, la SIM, y el nombre, el tipo y el tamaño de sus archivos. Esto incluye mensajes privados y códigos de verificación. No envía los archivos, los mensajes de los grupos ni los que ya tenías.

**Si compartes el archivo de diagnóstico.** Lo creas a mano y lo lees antes. Tiene datos técnicos, como la versión y los ajustes. No tiene mensajes, números de teléfono, nombres, claves ni direcciones.

Tú eliges esos sistemas y esas direcciones. Lo que hagan con los datos depende de quien los administra.

No vendemos tus datos ni los compartimos con nadie.

## Qué puedes hacer

- Quitar el permiso de los contactos o de las notificaciones, en los ajustes de Android.
- Desactivar la API o Firebase, revocar las claves y eliminar los webhooks.
- Elegir cuántos días conserva OpenSMS la actividad de la API.
- Eliminar mensajes y conversaciones.
- Bloquear y desbloquear números.
- Elegir otra app de mensajes, o desinstalar OpenSMS.

No tenemos una copia de tus datos, así que no hay nada que pedirnos que borremos.

## Este sitio

No usa cookies, analítica ni formularios. Cloudflare, que administra su dirección, y GitHub, que lo aloja, pueden recibir la dirección IP de cada visitante, como pasa con cualquier sitio. GitHub [la conserva por seguridad](https://docs.github.com/en/pages/getting-started-with-github-pages/what-is-github-pages) (en inglés). Nosotros no la recibimos.

## Cambios

Si esta política cambia, publicaremos aquí la nueva versión, con su fecha. El código del proyecto conserva todas las anteriores.
