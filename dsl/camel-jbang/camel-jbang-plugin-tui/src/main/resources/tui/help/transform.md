# Transform

Work out a data mapping by trying it: the sample message (Before), the script, and what the script makes of the sample
(After), side by side.

## Usage
- Type or paste a sample message in **Before**, or press **Ctrl+F** to load it from a file
- Write the script in **Script**: it runs as you type, and **F5** runs it at once
- **After** shows the output, its Java class and the shape of a Map or List, or the error
- Use **Ctrl+Left/Right** to pick the language: simple, jsonpath, jq, xpath or groovy
- Use **Tab** (and **Shift+Tab**) to move between the panes; the pane with the focus gets the most room
- In **After**, use **Up/Down** and **PgUp/PgDn** to scroll

## Where it runs
- In the selected integration, when one is running: the script sees its beans and Camel version
- Otherwise in a local scratch context (a language such as jq or groovy is downloaded the first time)

It is the same evaluation as the AI tool camel_eval_expression, with its notes: a JSON path that finds nothing says
what the body has, and a JSON body is also tried as the data that unmarshal: json would give a route.

In a small terminal the script is a strip on top, with Before and After below it.
