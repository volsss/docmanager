local supported = {
  NOTE = true,
  TIP = true,
  IMPORTANT = true,
  WARNING = true,
  CAUTION = true
}

local labels = {
  NOTE = "ЗАМЕЧАНИЕ",
  TIP = "СОВЕТ",
  IMPORTANT = "ВАЖНО",
  WARNING = "ПРЕДУПРЕЖДЕНИЕ",
  CAUTION = "ВНИМАНИЕ"
}

local function remove_prefix(inlines, prefix)
  local result = pandoc.List()
  local remaining = #prefix

  for _, inline in ipairs(inlines) do
    if remaining > 0 and inline.t == "Str" then
      local value = inline.text

      if #value <= remaining then
        remaining = remaining - #value
      else
        inline.text = value:sub(remaining + 1)
        remaining = 0
        result:insert(inline)
      end
    else
      result:insert(inline)
    end
  end

  if result[1] and
      (result[1].t == "Space" or result[1].t == "SoftBreak") then
    table.remove(result, 1)
  end

  return result
end

local function prepend_label(inlines, kind)
  table.insert(inlines, 1, pandoc.Space())
  table.insert(
    inlines,
    1,
    pandoc.Strong({ pandoc.Str((labels[kind] or kind) .. ":") })
  )
end

function BlockQuote(el)
  if #el.content == 0 or el.content[1].t ~= "Para" then
    return nil
  end

  local first = el.content[1]
  local text = pandoc.utils.stringify(first.content)
  local kind = text:match("^%[!([A-Z]+)%]")

  if not kind or not supported[kind] then
    return nil
  end

  first.content = remove_prefix(first.content, "[!" .. kind .. "]")

  if #first.content == 0 and el.content[2] and
      (el.content[2].t == "Para" or el.content[2].t == "Plain") then
    table.remove(el.content, 1)
    first = el.content[1]
  end

  prepend_label(first.content, kind)

  return pandoc.Div(
    el.content,
    pandoc.Attr("", {"alert", "alert-" .. kind:lower()}, {
      ["custom-style"] = "Block Text"
    })
  )
end

function Div(el)
  local kind

  for _, class in ipairs(el.classes) do
    local candidate = class:upper()
    if supported[candidate] then
      kind = candidate
      break
    end
  end

  if not kind then
    return nil
  end

  if el.content[1] and el.content[1].t == "Div" and
      el.content[1].classes[1] == "title" then
    table.remove(el.content, 1)
  end

  local first = el.content[1]
  if first and (first.t == "Para" or first.t == "Plain") then
    prepend_label(first.content, kind)
  else
    table.insert(
      el.content,
      1,
      pandoc.Para({ pandoc.Strong({ pandoc.Str((labels[kind] or kind) .. ":") }) })
    )
  end

  el.attributes["custom-style"] = "Block Text"
  return el
end
