# RunemageTracker for BatMUD
## Helper plugin for testing runemage runes in [BatMUD](https://www.bat.org/)

BatMUD's Runemages cast spells using a combination of four runes. There are a total of 45 runes (to my knowledge) of which three are considered base runes (offensive, defensive and neutral).

In order to find workable spells from all possible combinations I used Excel the first time I had to do this research. As I need to do it again for my secondary character I decided to create a python program to track my tested runes. However, the ensuing copy-paste marathon was too much for me, so I decided to create a plugin for the BatClient instead. (It's been over a decade since I worked with Java, so I had a little help from Claude.ai.)

The plugin simply queues up the next rune for you and sends the chant to the main window when you click it. You need to mark yourself if it worked or not. I don't have any fancy way to display the results yet, so check your results mudside (runespells) or parse through the json-file in client root.

### Building:
- Edit the source file (.java) and insert your own runes (comments will guide you to the right vars), as runes vary between players.
- You'll need to install Java JDK (v.8+) to build.
- Have BatClient's [bat_interfaces.jar](https://www.bat.org/batclient/lib/bat_interfaces.jar) in your build directory.
- Run the shell script (chmod +x build.sh && sh build.sh) in linux or the batch file (build.bat) in Windows.
- Copy the resulting jar-file to BatClient's plugin-folder: /home/$USER/batclient/plugins in Linux or C:\USERS\[USER]\batclient\plugins (I think) in Windows.

I might make a prebuilt version with an external file to store the runes in, or maybe you could help me with it.

### Screenshot:
<img width="2256" height="1504" alt="2026-12-13-15:51:09-screenshot" src="https://github.com/user-attachments/assets/6ab2dfc0-71df-46a1-9989-32e5e2af58da" />
RunemageTracker in lower right corner of my BatClient setup.<br>

### Disclaimer:
This plugin has not been approved by the wizardry of BatMUD and is therefore subject to be removed at their request.
