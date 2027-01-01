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

Debug builds can give a shader the weather (the uniforms `weatherRain` and
others) of a place you set; before that nothing is asked. While such a
shader is shown, about once an hour, the place rounded to a tenth of a degree
(about 10 km) goes to the weather service, Open-Meteo.com or the server you
chose, which also sees your internet address, as every server does. The place
is a town, or where the phone is if you choose that: then Android asks you for
the rough location, and the app looks for it about once an hour, or every 15
minutes while it is not found, only while such a shader or one that reads
`location` is shown, also as the wallpaper with the app closed. While you
search for a town, what you type goes to Open-Meteo.com with the language of the
phone. No name, no identifier and not the app is sent.
[Open-Meteo](https://open-meteo.com/en/terms) may keep both in its logs for
up to 90 days. The place and the last answer stay on the device, left out of
backups; **Turn off** deletes both. A shader can read the rounded place (`location`), so a
screenshot, a film or what it keeps (`keep=`) can show it.

Debug builds can load a picture from the web that a Markdown page names,
when you tap it and not before. Its server, and any it passes the request on
to, sees the picture's address and your internet address, as with every
picture on the web; not the app, the page or anything of yours. The picture
stays in memory and is never saved.

Debug builds put a small hidden file, `.shadereditor-from`, into a shader you
share as a ZIP, with random numbers, a checksum of the files and whether some
were left out: they name neither you nor your phone, but who has two such ZIPs
can see that they have a common origin and about how many sharings lie between.

Debug builds have Git. A token or a password you sign in with over HTTPS
stays on the device, encrypted with a key of Android's key store and left
out of backups. It is sent only to the host you gave it for, to clone,
pull and push. Over SSH the app signs in with a key made on the device, whose
private half never leaves Android's key store; a host gets the public half.
Settings, Git sign-ins, shows what is kept and removes it.

If you have any questions or suggestions about my Privacy Policy, do not
hesitate to contact me.
