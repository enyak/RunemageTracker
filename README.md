# RunemageTracker for BatMUD
## Helper plugin for testing runemage runes in [BatMUD](https://www.bat.org/)

BatMUD's Runemages chant spells using a combination of four runes. There are a total of 45 runes (to my knowledge) of which three are the base runes (offensive, defensive and neutral). Runes and the combinations used for chants are personal for each player and cannot be copied.

In order to find workable spells from all possible combinations I used Excel the first time I had to do this research. As I need to do it again for my secondary character I decided to create a python program to keep track of tested chants. However, even the ensuing copy-paste marathon was too much for me, so I decided to create a plugin for the [BatClient](https://www.bat.org/play/batclient).

It's been over a decade since I worked with Java, so I had to ask for some assistance from [Claude](https://claude.ai).

The plugin simply queues up the next combination of runes for you and can send the chant to the main window with a click of the mouse. You then need to mark if the chant worked or not in the plugin window. I don't have any fancy way to display the results yet, so check your results mudside (runespells) or parse through the json-file stored in the client root.

### Installation
1. Copy RunemageTracker.jar to Batclient's plugin folder.
2. Restart your client.

### Uninstallation
Once you have managed to find all spells, this plugin and it's data file are useless.
1. Remove RunemageTracker.jar from your client's plugins folder.
2. Restart your client.

### Usage
1. The second tab in the plugin (Setup) allows you to enter the names of your runes.
2. On first tab you click 'Next untested' to jump to an untested combination of runes.
3. Clicking 'Send chant' sends the chant to your main window.
4. If chant doesn't match a spell, the Tracker jumps to the next combination.
5. If the chant is successful, you make a 'Note' and click 'Works'.

### Runedata
The plugin creates a file called runemage_progress.json in your client's root folder. This file contains all your tested combinations, so keep it backed up.
Remember to move the file somewhere else when you decide to start this process with your secondary character.

### Screenshot:
<img width="2256" height="1504" alt="2026-12-13-15:51:09-screenshot" src="https://github.com/user-attachments/assets/6ab2dfc0-71df-46a1-9989-32e5e2af58da" />
RunemageTracker in lower right corner of my BatClient setup.<br>

### Disclaimer:
This plugin has not been approved by the wizardry of BatMUD and is therefore subject to be removed at their request.
Please do not change the program in any way that violates BatMUD's rules for [robotting](https://www.bat.org/help/help?str=robot&htype=extra).
