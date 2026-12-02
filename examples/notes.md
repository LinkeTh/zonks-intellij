# Notes with diagrams

Select the **Zonks** editor tab to see both diagrams inline. To save one, right-click inside its source and choose **Export Mermaid Diagram as PNG…**.

## title
- list
- list
- tentry

A checkout flowchart:

```mermaid
---
title: 234
---
flowchart LR
    A[Write Markdown] --> B{Has a diagram?}
    B -- yes --> C[Zonks renders it]
    B -- no --> D[Plain text]
```

A sequence diagram:

```zonks
---
title: 234
config:
  fontFamily: courier
  sequence:
    useMaxWidth: false
---
sequenceDiagram
    Alice->>Bob: Hello
    Bob-->>Alice: Hi
```

And a block with an error, shown with its message:

```mermaid
flowchart LR
    A[Start --> B
```

