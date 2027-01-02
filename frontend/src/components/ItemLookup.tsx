import { Select } from '@mantine/core';
import { useDebouncedValue } from '@mantine/hooks';
import { useState } from 'react';
import { useItems } from '../api/queries';

export function ItemLookup({ value, onChange, required, disabled, error }: {
  value: string | null; onChange: (value: string | null) => void; required?: boolean; disabled?: boolean; error?: React.ReactNode;
}) {
  const [search, setSearch] = useState('');
  const [picked, setPicked] = useState<{ value: string; label: string }>();
  const [debounced] = useDebouncedValue(search.trim(), 250);
  const items = useItems({ page: 0, size: 20, search: debounced });
  const options = (items.data?.content ?? []).map((item) => ({ value: String(item.id), label: item.sku + ' — ' + item.name }));
  if (picked?.value === value && !options.some((option) => option.value === value) && picked) options.unshift(picked);

  return <Select
    label="Item"
    placeholder={required ? 'Search inventory by SKU or name' : 'All items'}
    required={required}
    disabled={disabled}
    clearable
    searchable
    data={options}
    value={value}
    nothingFoundMessage={items.isFetching ? 'Searching…' : 'No matching items'}
    error={error || (items.isError ? 'Could not load inventory. Try searching again.' : undefined)}
    filter={({ options }) => options}
    onSearchChange={setSearch}
    onChange={(next) => { setPicked(options.find((option) => option.value === next)); onChange(next); }}
  />;
}
