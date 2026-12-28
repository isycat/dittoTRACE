# Suppliers of parts

What suppliers offer to programs and what their terms allow is in the kernel's
[docs/manufacturer-parts.md](https://github.com/isycat/dittoTRACE-kernel/blob/dev/docs/manufacturer-parts.md). `dittotrace-suppliers` neither goes
online nor keeps anything: it says which call to make, and the host makes it, on the computer of whoever uses the program.

## Parts from LCSC

`Lcsc.search` makes the signed call and `Lcsc.read` reads the answer into the parts that the kernel's `PartCatalogue` takes. The key belongs to the
user and stays on their computer, in the key store of its system.

## Drawings from EasyEDA

`dittotrace.suppliers.easyeda` turns what EasyEDA has for a number of LCSC into a symbol, a footprint and the place of a 3D model. For each part:

1. `EasyEdaAsker.next(number, kept, now)` gets what the host has kept for the part, if anything, and says to use it, to make a call, or to wait.
2. The host makes the call and hands the status and the text to `take`. Where the answer `isKept`, it stores the text and the time.
3. `EasyEdaPart` has the symbol and the footprint, and says in words what could not be read and which pins have no pad.
4. The model is a file of its own: `ask(model.step, now)`, then `answered`, and `footprintWithModel` puts it where it belongs. Its files never change, so one that is stored is good for ever.

EasyEDA lets no other website ask for parts, so this works in a desktop app and not in a page in a browser. The models can be had from both.

EasyEDA is not to be bothered more than need be:

- it is asked for a part only when somebody picks it, never for a list or ahead of time;
- there is one call at a time and a second between two;
- an answer is good for 30 days, and that there is nothing for a part is good for one day. Asking anew by hand works from a minute on;
- after a refusal nothing is asked for a minute, then two, four and so on up to an hour, or for as long as EasyEDA says. An older answer is used meanwhile;
- a part that is in a design has its drawings there and needs no call.

EasyEDA rounds to four places of a hundredth of an inch, so that sizes come out some nanometres off. Those of pads and lines are rounded to a ten
thousandth of a millimetre, which gives back what was drawn. The body of the part gives the courtyard, which EasyEDA does not have. Pins hardly ever
say what kind they are; such a pin becomes a passive one. EasyEDA's drawings are made by many hands: look at a footprint before ordering, as with any.
