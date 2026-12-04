function formatDateOnly(value) {
  if (value === null || value === undefined || value === '') return '';

  if (value instanceof Date) {
    if (Number.isNaN(value.getTime())) return '';

    // node-postgres materializes DATE values at local midnight.
    return [
      String(value.getFullYear()).padStart(4, '0'),
      String(value.getMonth() + 1).padStart(2, '0'),
      String(value.getDate()).padStart(2, '0')
    ].join('-');
  }

  const text = String(value);
  const datePrefix = /^(\d{4}-\d{2}-\d{2})/.exec(text);
  return datePrefix ? datePrefix[1] : text.slice(0, 10);
}

module.exports = formatDateOnly;
