local function metadata_string(metadata, key, fallback)
  local value = metadata[key]

  if value == nil then
    return fallback
  end

  return pandoc.utils.stringify(value)
end

function Pandoc(document)
  local max_depth = tonumber(metadata_string(document.meta, "toc-depth", "2")) or 2
  local title = metadata_string(document.meta, "toc-title", "Содержание")
  local headings = {}

  document:walk({
    Header = function(header)
      if header.level <= max_depth and header.identifier ~= "" then
        table.insert(headings, header)
      end
    end
  })

  if #headings == 0 then
    return nil
  end

  local blocks = pandoc.List()
  blocks:insert(pandoc.Para({pandoc.Strong({pandoc.Str(title)})}))

  for _, header in ipairs(headings) do
    local inlines = pandoc.List()

    if header.level > 1 then
      inlines:insert(pandoc.Str(string.rep("\194\160", (header.level - 1) * 2)))
    end

    inlines:insert(pandoc.Link(header.content, "#" .. header.identifier))
    blocks:insert(pandoc.Para(inlines))
  end

  for _, block in ipairs(document.blocks) do
    blocks:insert(block)
  end

  document.blocks = blocks
  return document
end