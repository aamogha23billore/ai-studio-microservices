import { render, screen, fireEvent } from '@testing-library/react';
import { Workspace } from './App';
import { authFetch } from './auth';
beforeEach(() => authFetch.mockResolvedValue({ok:true,status:200,json:async()=>[]}));
jest.mock('./auth', () => ({ authFetch: jest.fn(), initializeAuth: jest.fn(), accountName: jest.fn(), signOut: jest.fn() }));

test('opens the chat workspace by default', () => {
  render(<Workspace />);
  expect(screen.getByRole('heading', { name: 'AI Chat' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Ask AI' })).toBeVisible();
});

test('switches to the image workspace and shows the provider notice', () => {
  render(<Workspace />);
  fireEvent.click(screen.getByRole('button', { name: /Image Studio/ }));
  expect(screen.getByRole('heading', { name: 'Image Studio' })).toBeInTheDocument();
  expect(screen.getByText(/Image generation is currently unavailable/)).toBeVisible();
});
