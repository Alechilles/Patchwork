---
title: "Core Operations"
order: 4
published: true
draft: false
---

# Core Operations

Parent: [Authoring Guides](/mod/patchwork/authoring-guides) | [Home](/mod/patchwork/home)

An operation is one requested change. Read the target JSON before choosing one: the right operation depends on whether a field already exists and whether you are changing an object or an array.

## JSON Pointers in Plain Language

`Path` starts with `/` and walks through JSON property names or array positions. For example, `/Container/Capacity` means the `Capacity` property inside `Container`; `/Tags/0` means the first array entry.

If a property name itself contains `/`, write it as `~1`. If it contains `~`, write it as `~0`. Array indexes are zero-based: the first entry is `0`. For an array append with `Add`, use `-` as the final path token, such as `/Tags/-`.

## Add

`Add` adds or overwrites an object property, or inserts into an existing array.

```json
{ "Op": "Add", "Path": "/Tags/-", "Value": "MyMod" }
```

The parent location must already exist. For an object property, `Add` is useful when a new field is acceptable; do not use it when you want a missing field to be an error.

## Replace

`Replace` changes a property or array entry that already exists.

```json
{ "Op": "Replace", "Path": "/Container/Capacity", "Value": 48 }
```

Use it when your patch should fail loudly if the upstream asset no longer has the expected field.

## Merge

`Merge` combines an object into an existing object, keeping unrelated properties.

```json
{
  "Op": "Merge",
  "Path": "/Interaction",
  "Value": { "Cooldown": 20, "Enabled": true }
}
```

Both the selected target and `Value` must be JSON objects. It is not an array operation.

Use an empty `Path` to merge the document root. A root merge creates missing
top-level objects and preserves unrelated existing fields:

```json
{"Op":"Merge","Path":"","Value":{"RandomAttachmentSets":{"MyMod":{}}}}
```

## Remove

`Remove` deletes an existing object property or array entry.

```json
{ "Op": "Remove", "Path": "/DeprecatedField" }
```

Use an optional operation only if the field may legitimately be absent across supported setups:

```json
{ "Op": "Remove", "Path": "/OldIntegration", "Required": false }
```

## Insert

`Insert` adds `Value` to an existing array. It defaults to the end, or you can place it at the start, before, or after an anchor.

```json
{
  "Op": "Insert",
  "Path": "/Interactions",
  "Position": "After",
  "Find": { "Id": "Open" },
  "Value": { "Id": "Inspect", "Type": "Inspect" }
}
```

`Before` and `After` require `Find`. Use `Existing` to skip insertion when equivalent content is already present:

```json
{
  "Op": "Insert",
  "Path": "/Interactions",
  "Existing": { "Id": "Inspect" },
  "Value": { "Id": "Inspect", "Type": "Inspect" }
}
```

## Wrap

`Wrap` puts the value that is already at `Path` inside a new value. Use it when you need a new parent around something, for example to run an existing interaction only under a condition.

```json
{
  "Op": "Wrap",
  "Path": "/Interactions/Primary",
  "Value": {
    "Type": "Condition",
    "Flying": false,
    "Next": { "$Original": true },
    "Failed": "MyMod_Air_Slam"
  }
}
```

Write the new value in `Value` and put `{ "$Original": true }` exactly once, where the existing value should go. The existing value can be a text reference, an object, or a list.

`Replace` would throw away whatever another mod put at that path. `Wrap` keeps it, so two mods can wrap the same value: the patch that runs later ends up on the outside. Set `Priority` if the order matters to you.

To wrap an entry of a list, point `Path` at the list and pick the entry with `Match`, the same way the [matching operations](/mod/patchwork/array-and-matching-operations) do:

```json
{
  "Op": "Wrap",
  "Path": "/Interactions",
  "Match": { "Type": "Charge" },
  "Value": { "Type": "Condition", "Flying": false, "Next": { "$Original": true } }
}
```

Avoid a number in `Path`, such as `/Interactions/2`. If another mod adds or removes an entry in that list first, the number can point at a different entry, and your wrap lands on the wrong one. `Match` finds the entry by what it contains. `MatchPolicy` works as it does elsewhere: `ExactlyOne` by default, or `First`, `Last`, or `All`. If another mod already wrapped the entry, it no longer matches, so your wrap fails, or is skipped with `"Required": false`, instead of wrapping something else.

If your wrapper only works around one kind of value, add `Expect` (`String`, `Object`, or `Array`). With `"Required": false`, the step is then skipped when the value is a different kind, for example because another mod already wrapped it:

```json
{
  "Op": "Wrap",
  "Path": "/Interaction",
  "Expect": "String",
  "Required": false,
  "Value": { "Type": "Sequence", "Steps": [ { "$Original": true } ] }
}
```

Good to know:

- If the list you want to extend already exists, `Insert` is simpler than `Wrap`.
- The path must exist in the target file itself. A value the asset inherits from its `Parent` is not there; wrap it in the parent asset.
- A `Value` without the marker, or with more than one, is an error that `Required: false` does not hide.
- `Wrap` needs a Patchwork version that knows it. Older versions reject the whole patch file.

For safe edits to an array entry selected by its contents, continue to [Array and Matching Operations](/mod/patchwork/array-and-matching-operations).
