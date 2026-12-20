# Transform

Work out a data mapping by trying it: the input of a step (Before), its script, and what the script makes of it
(After), side by side.

## Usage
- Type or paste a sample message in **Before**, press **Ctrl+F** to load it from a file, or **t** in History or Errors
- Write the script of the step: it runs as you type, and **F5** runs it at once
- **After** shows the output, its Java class and the shape of a Map or List, or the error
- **F7** shows in **After** what the step changed: the diff of its input and its output, with the changed lines
  marked; the keys of JSON are sorted on both sides and the commas at the
  end of a line left out, so a changed or added field is one line (**F7** again shows the output)
- Use **Tab** (and **Shift+Tab**) to move between the panes; the pane with the focus gets the most room
- In **After**, use **Up/Down** and **PgUp/PgDn** to scroll

## A real message
Press **t** on a step in History, or on an error in Errors: Transform opens with that message as the sample. Its
headers and variables go with it, so `${header.CamelFileName}` reads them as in the route. The line above the panes
says where the message came from, and Before how many headers and variables it has.

## Steps
A mapping is mostly more than one step, as in a route: unmarshal the sample with a data format, transform it with a
script, marshal the result. The line above the panes shows the steps, with a ✓ or ✗ for how each went.

- **Ctrl+N** adds a step after the selected one
- **Ctrl+D** removes the selected step (press it twice when the step has a script)
- **Ctrl+Left/Right** selects the step before or after: the panes show that step
- **Ctrl+Up/Down** changes what the step is: simple, jsonpath, jq, xpath or groovy, or unmarshal or marshal
- The script of unmarshal and marshal is a data format and its options, as in a route: `csv useMaps=true`,
  `jacksonXml prettyPrint=true`, or the options as JSON: `csv {"delimiter": ";"}`

The first step gets the sample; each next step gets the output of the one before, and Before shows it. A Map or List
goes to the next step as JSON, as `marshal: json` would give it. A step without a script passes its input on.

## Fix with AI
Press **Shift+F8** to ask the AI to fix the script of the selected step: the AI panel opens with a question that
holds the input of the step, its script, and the error or what it gives now. Add what you want it to give, and send.
The AI tries its fix with camel_eval_expression or camel_eval_dataformat, then hands the script back, as the AI panel's
**/write** mode says:
- **confirm**: a diff shows the change of the script; **Enter** applies it, **Esc** rejects it
- **auto**: the script is applied
- **live**: the script is typed into the script pane; **Esc** cancels it

The steps then run with the new script, and the AI is told what the step gives.

## Into the route
When the steps work on a message of the integration (t in History or Errors), press **Ctrl+S** to write them into
the route: they become route steps (unmarshal, setBody with the script, marshal) in the DSL of the route file (YAML,
XML or Java), placed before the step the message was at. A diff shows what changes in the file: **Enter** writes it,
**Esc** cancels. In dev mode the integration reloads the file.

Ctrl+S needs every step to run fine first. A typed sample, or one from a file, has no place in a route: take a
message with t to write the steps.

## Where it runs
- In the selected integration, when one is running: the steps see its beans and Camel version
- Otherwise in a local scratch context (a language or data format such as jq, groovy or csv is downloaded the first
  time)

It is the same evaluation as the AI tools camel_eval_expression and camel_eval_dataformat, with their notes: a JSON
path that finds nothing says what the body has, and a JSON body is also tried as the data that unmarshal: json would
give a route.

In a small terminal the script is a strip on top, with Before and After below it.
