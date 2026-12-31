# Privacy Policy

Shader Editor does not collect any personal information.

A shader can listen to the microphone (the uniform `micAmplitude`, or
the uniform `microphoneSamples`). The app asks for the permission when a
shader first does, and listens only while such a shader is shown and the
picture is not paused; Android shows its microphone icon then. The sound
stays in memory for the picture to read, a few thousandths of a second of
it: it is never saved or sent anywhere.

A shader can also read what your phone plays (the uniform `playbackSamples`),
all apps together. Android allows that only with the microphone permission;
the app says so before it asks, and such a shader does not use the
microphone. It is one permission for both: once you gave it, a shader that
listens to the microphone does not ask again. What the phone plays is read
only while such a shader is shown and the picture is not paused, stays in
memory for the picture, and is never saved or sent anywhere.

A shader can read your notifications' number and age (`notificationCount`,
`lastNotificationTime`) and which ones come and go (`notificationEvents`),
once you gave the app notification access. It gets of each its colour,
whether it is ongoing, a number and the time, never a text, title, app or
channel name. Colour and time can still hint at which app it was, and a
screenshot or screen recording shows what the shader draws from them.
The app itself saves, logs or sends none of it. What a shader draws from it
can be kept with the shader (`keep=`) and goes along when you share that
state, a picture or a film. To tell one notification
from another the app holds Android's identifier of it in memory while it
stands.

Debug builds have Git. A token or a password you sign in with over HTTPS
stays on the device, encrypted with a key of Android's key store and left
out of backups. It is sent only to the host you gave it for, to clone,
pull and push. Settings, Git sign-ins, shows what is kept and removes it.

If you have any questions or suggestions about my Privacy Policy, do not
hesitate to contact me.
