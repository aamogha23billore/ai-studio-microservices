import { render, screen, fireEvent } from '@testing-library/react';
import App from './App';

test('opens the chat workspace by default', () => {
  render(<App />);
  expect(screen.getByRole('heading', { name: 'AI Chat' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Ask AI' })).toBeVisible();
});

test('switches to the image workspace and shows the provider notice', () => {
  render(<App />);
  fireEvent.click(screen.getByRole('button', { name: /Image Studio/ }));
  expect(screen.getByRole('heading', { name: 'Image Studio' })).toBeInTheDocument();
  expect(screen.getByText(/External providers are disabled/)).toBeVisible();
});
